package com.lumio.matching.domain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.JobRequirements;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.common.matching.MatchAssessment.Check;
import com.lumio.common.matching.MatchAssessment.ExperienceSignal;
import com.lumio.common.matching.MatchAssessment.Preference;
import com.lumio.common.matching.MatchAssessment.ScoreComponent;
import com.lumio.common.matching.MatchAssessment.Signals;
import com.lumio.common.matching.MatchAssessment.SkillEvidence;
import com.lumio.common.matching.MatchAssessment.SkillsSignal;
import com.lumio.common.matching.MatchAssessment.TitleSignal;
import com.lumio.common.matching.MatchLabels;
import com.lumio.common.matching.MatchWeights;
import com.lumio.common.matching.TitleAliases;
import com.lumio.common.skills.SkillCatalog;

/**
 * Reproducible weighted comparison. Dimensions without data are left out, the remaining weights are rescaled,
 * and what was left out is reported. No model and no per-candidate text generation: every number is explainable.
 *
 * <p>v3 compares the title with the candidate's target titles through {@link TitleAliases}, years of experience
 * with the years a listing asks for, and skills weighted by importance (required 1, preferred or mentioned 0.5).
 * v4 labels only listings whose title is in range of a target title (a strong or partial fit), and no longer counts
 * a word an unrelated role shares with a target ("Software Sales Executive" for a Software Engineer).
 */
public final class CompatibilityScorer {

	public static final String VERSION = "match-v4";

	/** City names commonly written two ways. */
	private static final Map<String, String> PLACES = Map.of("bengaluru", "bangalore", "gurugram", "gurgaon",
			"bombay", "mumbai", "madras", "chennai", "cochin", "kochi", "mysuru", "mysore", "calcutta", "kolkata",
			"trivandrum", "thiruvananthapuram");
	private static final Set<String> PLACE_NOISE = Set.of("india", "in", "remote", "hybrid", "onsite", "office", "and",
			"or", "the", "city", "area", "region", "state");

	private final EligibilityRules rules = new EligibilityRules();

	public MatchAssessment assess(JobRequirements job, CandidateFacts candidate, MatchWeights weights) {
		return assess(job, candidate, weights, MatchLabels.defaults());
	}

	public MatchAssessment assess(JobRequirements job, CandidateFacts candidate, MatchWeights weights, MatchLabels labels) {
		List<Check> checks = rules.evaluate(job, candidate);
		List<Preference> preferences = preferences(job, candidate);

		Set<String> held = heldSkills(candidate);
		Set<String> applied = lower(candidate.appliedSkills());
		List<String> matched = new ArrayList<>();
		List<String> missing = new ArrayList<>();
		List<SkillEvidence> evidence = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>();
		double earned = 0;
		double possible = 0;
		int keyTotal = 0;
		int keyMatched = 0;
		boolean anyKey = job.skills().stream().anyMatch(s -> s.importance() != JobRequirements.Importance.MENTIONED);
		for (var skill : job.skills()) {
			String key = SkillCatalog.canonical(skill.name()).toLowerCase(Locale.ROOT);
			if (!seen.add(key)) continue;
			double value = skill.importance() == JobRequirements.Importance.REQUIRED ? 1 : 0.5;
			boolean counted = !anyKey || skill.importance() != JobRequirements.Importance.MENTIONED;
			possible += value;
			if (counted) keyTotal++;
			if (held.contains(key)) {
				earned += value;
				if (counted) keyMatched++;
				matched.add(skill.name());
				evidence.add(new SkillEvidence(skill.name(), skill.evidence(),
						applied.contains(key) ? "Experience or projects" : "Resume skills"));
			}
			else {
				missing.add(skill.name());
				evidence.add(new SkillEvidence(skill.name(), skill.evidence(), null));
			}
		}
		// Skills outside the catalog still count when the listing names them.
		String description = job.description() == null ? "" : job.description();
		String text = description.toLowerCase(Locale.ROOT);
		for (String skill : candidate.listedSkills()) {
			String key = SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT);
			if (!seen.contains(key) && !SkillCatalog.namesASkill(skill)
					&& SkillCatalog.names(description, text, skill) && seen.add(key)) {
				matched.add(skill);
				evidence.add(new SkillEvidence(skill, "Named in the listing", "Resume skills"));
				earned++;
				possible++;
				keyMatched++;
				keyTotal++;
			}
		}

		boolean skillsComparable = possible > 0 && !held.isEmpty();
		Double skillShare = skillsComparable ? earned / possible : null;
		Experience experience = experience(job.experience(), candidate);
		TitleAliases.Fit title = TitleAliases.fit(job.title(), candidate.targetRoles());

		List<ScoreComponent> breakdown = new ArrayList<>();
		List<String> absentData = new ArrayList<>();
		add(breakdown, absentData, "Skills", weights.skills(), skillShare,
				held.isEmpty() ? "No confirmed resume skills" : "The listing names no recognised skills");
		add(breakdown, absentData, "Experience", weights.experience(), experience.value(), experience.missingReason());
		Check education = checks.stream().filter(check -> check.rule().equals("education")).findFirst().orElseThrow();
		add(breakdown, absentData, "Education", weights.education(),
				!education.stated() || education.result().equals("UNKNOWN") ? null
						: education.result().equals("PASS") ? 1.0 : 0.0,
				education.stated() ? "Degree fit could not be decided" : "The listing states no degree requirement");
		add(breakdown, absentData, "Job title", weights.role(), title == null ? null : title.value(),
				"No target job titles in your profile");
		add(breakdown, absentData, "Location and work mode", weights.location(),
				share(preferences, Set.of("location", "work_mode")), "Location and work mode could not be compared");
		add(breakdown, absentData, "Other preferences", weights.other(), share(preferences, Set.of("employment_type")),
				"Employment type could not be compared");

		// Preferences and years alone say nothing about fit, so they cannot produce a score by themselves.
		Integer score = null;
		int totalWeight = breakdown.stream().mapToInt(ScoreComponent::weight).sum();
		if ((skillsComparable || title != null) && totalWeight > 0) {
			score = (int) Math.round(breakdown.stream().mapToDouble(c -> (double) c.weight() * c.percent()).sum() / totalWeight);
		}
		// With target titles, Matches holds only the kind of work they name; skills alone don't bring a role in.
		boolean offTarget = title != null && !TitleAliases.inRange(title);

		String failures = checks.stream().filter(check -> check.result().equals("FAIL")).map(Check::reason)
				.collect(Collectors.joining(" "));
		String explanation = !failures.isEmpty() ? failures
				: score == null ? "There is not enough information to estimate compatibility."
						: offTarget && title.level().equals("OFF_TARGET") ? "This role is outside the job titles you're targeting."
						: offTarget ? "This title doesn't clearly match the job titles you're targeting."
								: "An estimate from the information available. It is not a prediction of selection.";
		Signals signals = new Signals(titleSignal(title), experience.signal(),
				skillsSignal(skillShare, keyMatched, keyTotal, held.isEmpty()));
		return new MatchAssessment(rules.verdict(checks), checks, preferences, score, List.copyOf(breakdown),
				List.copyOf(absentData), List.copyOf(matched), List.copyOf(missing), List.copyOf(evidence), explanation,
				VERSION, labels.label(score, offTarget), signals);
	}

	static Set<String> heldSkills(CandidateFacts candidate) {
		Set<String> held = lower(candidate.listedSkills());
		held.addAll(lower(candidate.appliedSkills()));
		return held;
	}

	private record Experience(Double value, String missingReason, ExperienceSignal signal) { }

	/**
	 * Years held against years asked. Meeting the minimum is a full match; well above a stated range counts a
	 * little less; each year short costs more when little is asked. Internships are not counted as years.
	 */
	private static Experience experience(JobRequirements.Experience asked, CandidateFacts candidate) {
		if (asked == null) {
			return new Experience(null, "The listing doesn't say how much experience it wants",
					new ExperienceSignal("UNKNOWN", null, null, candidate.experienceMonths(),
							"The listing doesn't say how much experience it wants."));
		}
		int min = asked.minimumYears();
		Integer max = asked.maximumYears();
		Integer months = candidate.experienceMonths();
		if (months == null) months = bandMonths(candidate.experienceBand());
		String askedText = askedText(min, max);
		if (months == null) {
			return new Experience(null, "Your years of experience aren't known",
					new ExperienceSignal("UNKNOWN", min, max, null, "Asks for " + askedText + "."));
		}
		double years = months / 12.0;
		String detail = "Asks for " + askedText + "; you have " + heldText(months) + ".";
		if (years >= min) {
			boolean wellAbove = max != null && years > max + 2;
			return new Experience(wellAbove ? 0.6 : 1.0, null,
					new ExperienceSignal(wellAbove ? "ABOVE" : "MEETS", min, max, months, detail));
		}
		double gap = min - years;
		double value = Math.max(0, 1 - gap / Math.max(2.0, min));
		return new Experience(value, null, new ExperienceSignal(gap <= 1 ? "CLOSE" : "BELOW", min, max, months, detail));
	}

	/** The lower end of an onboarding experience band, used only when the resume gives no dated roles. */
	private static Integer bandMonths(String band) {
		if (band == null) return null;
		return switch (band) {
			case "ENTRY" -> 0;
			case "EARLY_CAREER" -> 12;
			case "MID_CAREER" -> 36;
			case "SENIOR" -> 84;
			default -> null;
		};
	}

	private static String askedText(int min, Integer max) {
		if (max != null && max > min) return min + "–" + max + " years";
		if (min == 0) return "no prior experience";
		return min + "+ " + (min == 1 ? "year" : "years");
	}

	private static String heldText(int months) {
		if (months <= 0) return "none outside internships";
		if (months < 12) return months + (months == 1 ? " month" : " months");
		double years = Math.round(months / 12.0 * 10) / 10.0;
		String text = years == Math.floor(years) ? String.valueOf((int) years) : String.valueOf(years);
		return text + (years == 1 ? " year" : " years");
	}

	private static TitleSignal titleSignal(TitleAliases.Fit title) {
		if (title == null) return new TitleSignal("UNKNOWN", null, "Add the job titles you want to compare titles.");
		String target = "“" + title.target() + "”";
		return switch (title.level()) {
			case "STRONG" -> new TitleSignal("STRONG", title.target(), "Matches " + target + ".");
			case "PARTIAL" -> new TitleSignal("PARTIAL", title.target(), "Close to " + target + ".");
			case "OFF_TARGET" -> new TitleSignal("OFF_TARGET", title.target(), "Outside the job titles you're targeting.");
			default -> new TitleSignal("WEAK", title.target(), "Loosely related to " + target + ".");
		};
	}

	private static SkillsSignal skillsSignal(Double share, int matched, int total, boolean noSkills) {
		if (share == null) {
			return new SkillsSignal("UNKNOWN", 0, total,
					noSkills ? "Confirm your resume skills to compare them." : "The listing names no recognised skills.");
		}
		String fit = share >= 0.75 ? "STRONG" : share >= 0.4 ? "PARTIAL" : "WEAK";
		return new SkillsSignal(fit, matched, total, matched + " of " + total + " skills the listing names.");
	}

	private static Set<String> lower(List<String> skills) {
		return skills.stream().map(skill -> SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT))
				.filter(skill -> !skill.isBlank()).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	private static void add(List<ScoreComponent> breakdown, List<String> absentData, String name, int weight,
			Double value, String reason) {
		if (weight == 0) return;
		if (value == null) absentData.add(name + ": " + reason);
		else breakdown.add(new ScoreComponent(name, weight, (int) Math.round(value * 100)));
	}

	private static Double share(List<Preference> preferences, Set<String> names) {
		var known = preferences.stream()
				.filter(p -> names.contains(p.preference()) && !p.result().equals("UNKNOWN")).toList();
		if (known.isEmpty()) return null;
		return (double) known.stream().filter(p -> p.result().equals("MATCH")).count() / known.size();
	}

	private static List<Preference> preferences(JobRequirements job, CandidateFacts candidate) {
		return List.of(
				choice("employment_type", job.employmentType(), candidate.employmentTypes(), "employment type"),
				choice("work_mode", job.workMode(), candidate.workModes(), "work mode"),
				location(job, candidate));
	}

	private static Preference choice(String name, String offered, List<String> wanted, String label) {
		if (wanted.isEmpty() || offered == null || offered.isBlank() || offered.equals("UNKNOWN")) {
			return new Preference(name, "UNKNOWN", "The " + label + " could not be compared.");
		}
		return wanted.contains(offered)
				? new Preference(name, "MATCH", "The " + label + " matches your preference.")
				: new Preference(name, "MISMATCH", "The " + label + " differs from your preference.");
	}

	/** Any of the candidate's preferred locations, or their profile location; "Remote" matches remote roles. */
	private static Preference location(JobRequirements job, CandidateFacts candidate) {
		if ("REMOTE".equals(job.workMode())) return new Preference("location", "MATCH", "The role is remote.");
		List<String> wanted = !candidate.preferredLocations().isEmpty() ? candidate.preferredLocations()
				: candidate.location() == null || candidate.location().isBlank() ? List.of() : List.of(candidate.location());
		if (wanted.isEmpty() || job.location() == null || job.location().isBlank()) {
			return new Preference("location", "UNKNOWN", "The location could not be compared.");
		}
		Set<String> offered = places(job.location());
		boolean match = wanted.stream().anyMatch(place -> places(place).stream().anyMatch(offered::contains));
		return match ? new Preference("location", "MATCH", "The location matches yours.")
				: new Preference("location", "MISMATCH", "The role is in a different location.");
	}

	private static Set<String> places(String value) {
		return Arrays.stream(value.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
				.filter(word -> word.length() > 1 && !PLACE_NOISE.contains(word))
				.map(word -> PLACES.getOrDefault(word, word))
				.collect(Collectors.toSet());
	}
}
