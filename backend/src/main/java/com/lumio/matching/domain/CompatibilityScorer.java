package com.lumio.matching.domain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.JobRequirements;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.common.matching.MatchAssessment.Check;
import com.lumio.common.matching.MatchAssessment.Preference;
import com.lumio.common.matching.MatchAssessment.ScoreComponent;
import com.lumio.common.matching.MatchAssessment.SkillEvidence;
import com.lumio.common.matching.MatchWeights;
import com.lumio.common.skills.SkillCatalog;

/**
 * Reproducible weighted comparison. Dimensions without data are left out, the
 * remaining weights are rescaled, and what was left out is reported.
 */
public final class CompatibilityScorer {

	public static final String VERSION = "match-v2";

	private static final Set<String> TITLE_NOISE = Set.of("junior", "senior", "intern", "internship", "trainee",
			"graduate", "associate", "fresher", "entry", "level", "i", "ii");

	private final EligibilityRules rules = new EligibilityRules();

	public MatchAssessment assess(JobRequirements job, CandidateFacts candidate, MatchWeights weights) {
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
		int appliedCount = 0;
		for (var skill : job.skills()) {
			String key = SkillCatalog.canonical(skill.name()).toLowerCase(Locale.ROOT);
			if (!seen.add(key)) continue;
			double value = skill.importance() == JobRequirements.Importance.PREFERRED ? 0.5 : 1;
			possible += value;
			if (applied.contains(key)) appliedCount++;
			if (held.contains(key)) {
				earned += value;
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
		for (String skill : candidate.listedSkills()) {
			String key = SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT);
			if (!seen.contains(key) && SkillCatalog.find(skill).isEmpty()
					&& SkillCatalog.locate(job.description(), skill).isPresent() && seen.add(key)) {
				matched.add(skill);
				evidence.add(new SkillEvidence(skill, "Named in the listing", "Resume skills"));
				earned++;
				possible++;
			}
		}

		List<ScoreComponent> breakdown = new ArrayList<>();
		List<String> absentData = new ArrayList<>();
		boolean skillsComparable = possible > 0 && !held.isEmpty();
		add(breakdown, absentData, "Skills", weights.skills(), skillsComparable ? earned / possible : null,
				held.isEmpty() ? "No confirmed resume skills" : "The listing names no recognised skills");
		add(breakdown, absentData, "Experience and projects", weights.experience(),
				candidate.hasExperienceEvidence() && !seen.isEmpty() ? (double) appliedCount / seen.size() : null,
				candidate.hasExperienceEvidence() ? "The listing names no recognised skills"
						: "No confirmed experience or projects");
		Check education = checks.stream().filter(check -> check.rule().equals("education")).findFirst().orElseThrow();
		add(breakdown, absentData, "Education", weights.education(),
				!education.stated() || education.result().equals("UNKNOWN") ? null
						: education.result().equals("PASS") ? 1.0 : 0.0,
				education.stated() ? "Degree fit could not be decided" : "The listing states no degree requirement");
		Double role = roleAlignment(job.title(), candidate.targetRoles());
		add(breakdown, absentData, "Role alignment", weights.role(), role, "No target roles in your profile");
		add(breakdown, absentData, "Location and work mode", weights.location(),
				share(preferences, Set.of("location", "work_mode")), "Location and work mode could not be compared");
		add(breakdown, absentData, "Other preferences", weights.other(), share(preferences, Set.of("employment_type")),
				"Employment type could not be compared");

		// Preferences alone say nothing about fit, so they cannot produce a score by themselves.
		Integer score = null;
		int totalWeight = breakdown.stream().mapToInt(ScoreComponent::weight).sum();
		if ((skillsComparable || role != null) && totalWeight > 0) {
			score = (int) Math.round(breakdown.stream().mapToDouble(c -> (double) c.weight() * c.percent()).sum() / totalWeight);
		}

		String failures = checks.stream().filter(check -> check.result().equals("FAIL")).map(Check::reason)
				.collect(Collectors.joining(" "));
		String explanation = !failures.isEmpty() ? failures
				: score == null ? "There is not enough information to estimate compatibility."
						: "An estimate from the information available. It is not a prediction of selection.";
		return new MatchAssessment(rules.verdict(checks), checks, preferences, score, List.copyOf(breakdown),
				List.copyOf(absentData), List.copyOf(matched), List.copyOf(missing), List.copyOf(evidence), explanation,
				VERSION);
	}

	static Set<String> heldSkills(CandidateFacts candidate) {
		Set<String> held = lower(candidate.listedSkills());
		held.addAll(lower(candidate.appliedSkills()));
		return held;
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

	private static Double roleAlignment(String title, List<String> targetRoles) {
		Set<String> titleWords = words(title);
		Double best = null;
		for (String role : targetRoles) {
			Set<String> wanted = words(role);
			if (wanted.isEmpty()) continue;
			double fit = (double) wanted.stream().filter(titleWords::contains).count() / wanted.size();
			if (best == null || fit > best) best = fit;
		}
		return best;
	}

	private static Set<String> words(String value) {
		if (value == null) return Set.of();
		return Arrays.stream(value.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}+#]+"))
				.filter(word -> !word.isBlank() && !TITLE_NOISE.contains(word))
				.map(word -> word.equals("developer") || word.equals("dev") ? "engineer" : word)
				.collect(Collectors.toSet());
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

	private static Preference location(JobRequirements job, CandidateFacts candidate) {
		if ("REMOTE".equals(job.workMode())) return new Preference("location", "MATCH", "The role is remote.");
		if (candidate.location() == null || candidate.location().isBlank() || job.location() == null
				|| job.location().isBlank()) {
			return new Preference("location", "UNKNOWN", "The location could not be compared.");
		}
		Set<String> offered = words(job.location());
		return words(candidate.location()).stream().anyMatch(offered::contains)
				? new Preference("location", "MATCH", "The location matches yours.")
				: new Preference("location", "MISMATCH", "The role is in a different location.");
	}
}
