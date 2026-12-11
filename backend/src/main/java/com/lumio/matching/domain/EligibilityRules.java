package com.lumio.matching.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.DegreeLevel;
import com.lumio.common.matching.JobRequirements;
import com.lumio.common.matching.MatchAssessment.Check;
import com.lumio.common.skills.SkillCatalog;

/**
 * Hard requirements only. Preferences such as work mode never make a candidate
 * ineligible, and missing information is UNKNOWN rather than a pass or a fail.
 */
public final class EligibilityRules {

	private static final String PASS = "PASS";
	private static final String FAIL = "FAIL";
	private static final String UNKNOWN = "UNKNOWN";
	private static final Set<String> COMPUTING = Set.of("computer", "computing", "software", "information technology",
			"informatics", "mca", "bca");

	public List<Check> evaluate(JobRequirements job, CandidateFacts candidate) {
		return List.of(graduation(job, candidate), experience(job, candidate), education(job, candidate),
				skills(job, candidate));
	}

	/** Overall verdict across the requirements the listing actually states. */
	public String verdict(List<Check> checks) {
		if (checks.stream().anyMatch(check -> FAIL.equals(check.result()))) return "NOT_ELIGIBLE";
		List<Check> stated = checks.stream().filter(Check::stated).toList();
		long passed = stated.stream().filter(check -> PASS.equals(check.result())).count();
		if (passed == 0) return "INSUFFICIENT_DATA";
		return passed == stated.size() ? "ELIGIBLE" : "POTENTIALLY_ELIGIBLE";
	}

	private Check graduation(JobRequirements job, CandidateFacts candidate) {
		var required = job.graduation();
		if (required == null) return notStated("graduation_year", "The listing does not state a graduation year.");
		if (candidate.graduationYear() == null) {
			return stated("graduation_year", UNKNOWN, "Add your graduation year to check this.", required.evidence());
		}
		return required.accepts(candidate.graduationYear())
				? stated("graduation_year", PASS, "Your graduation year is accepted.", required.evidence())
				: stated("graduation_year", FAIL, "Your graduation year " + candidate.graduationYear()
						+ " is not among the years the listing accepts.", required.evidence());
	}

	private Check experience(JobRequirements job, CandidateFacts candidate) {
		var required = job.experience();
		if (required == null) return notStated("experience", "The listing does not state required experience.");
		if (!required.mandatory()) {
			return new Check("experience", UNKNOWN, false, "Experience is preferred, not required.", required.evidence());
		}
		int years = required.minimumYears();
		if (years == 0) return stated("experience", PASS, "The listing is open to freshers.", required.evidence());
		if (candidate.experienceMonths() != null) {
			// Counted from dated roles, internships excluded, so a shortfall of up to a year stays undecided.
			double held = candidate.experienceMonths() / 12.0;
			if (held >= years) {
				return stated("experience", PASS, "Your experience covers the " + years + " years asked.", required.evidence());
			}
			return years - held <= 1
					? stated("experience", UNKNOWN, "The listing asks for " + years
							+ " years; your resume shows a little less.", required.evidence())
					: stated("experience", FAIL, "The listing asks for at least " + years + " years of experience.",
							required.evidence());
		}
		// A band is a range of years, so a requirement inside the range cannot be decided.
		int[] range = bandRange(candidate.experienceBand());
		if (range == null) {
			return stated("experience", UNKNOWN, "Your experience level cannot be compared.", required.evidence());
		}
		if (years <= range[0]) {
			return stated("experience", PASS, "Your experience level covers " + years + " years.", required.evidence());
		}
		if (years > range[1]) {
			return stated("experience", FAIL, "The listing asks for at least " + years + " years of experience.",
					required.evidence());
		}
		return stated("experience", UNKNOWN, "The listing asks for " + years
				+ " years; confirm that you have that much.", required.evidence());
	}

	private static int[] bandRange(String band) {
		if (band == null) return null;
		return switch (band) {
			case "ENTRY" -> new int[] {0, 1};
			case "EARLY_CAREER" -> new int[] {1, 3};
			case "MID_CAREER" -> new int[] {3, 7};
			case "SENIOR" -> new int[] {7, 60};
			default -> null;
		};
	}

	private Check education(JobRequirements job, CandidateFacts candidate) {
		var required = job.education();
		if (required == null) return notStated("education", "The listing does not state a degree requirement.");
		var held = DegreeLevel.highestIn(candidate.degree());
		if (held.isEmpty()) {
			return stated("education", UNKNOWN, "Your degree level could not be read from your profile.",
					required.evidence());
		}
		if (held.get().compareTo(required.minimumLevel()) < 0) {
			return required.mandatory() && !required.equivalentAccepted()
					? stated("education", FAIL, "The listing requires a higher degree level.", required.evidence())
					: stated("education", UNKNOWN, "The listing mentions a higher degree level but may accept yours.",
							required.evidence());
		}
		if (!required.fields().isEmpty() && !fieldMatches(required.fields(), candidate)) {
			return stated("education", UNKNOWN, "Check whether your field of study is accepted.", required.evidence());
		}
		return stated("education", PASS, "Your degree meets the stated level.", required.evidence());
	}

	private static boolean fieldMatches(Set<String> fields, CandidateFacts candidate) {
		String held = (nullToEmpty(candidate.degree()) + " " + nullToEmpty(candidate.fieldOfStudy())).toLowerCase(Locale.ROOT);
		boolean computing = COMPUTING.stream().anyMatch(held::contains);
		return fields.stream().anyMatch(field -> held.contains(field)
				|| (computing && COMPUTING.stream().anyMatch(field::contains)));
	}

	private Check skills(JobRequirements job, CandidateFacts candidate) {
		var required = job.skills().stream()
				.filter(skill -> skill.importance() == JobRequirements.Importance.REQUIRED).toList();
		if (required.isEmpty()) return notStated("required_skills", "The listing does not mark any skill as required.");
		Set<String> held = CompatibilityScorer.heldSkills(candidate);
		String evidence = required.get(0).evidence();
		if (held.isEmpty()) {
			return stated("required_skills", UNKNOWN, "Confirm your resume skills to check this.", evidence);
		}
		List<String> absent = new ArrayList<>();
		for (var skill : required) {
			if (!held.contains(SkillCatalog.canonical(skill.name()).toLowerCase(Locale.ROOT))) absent.add(skill.name());
		}
		// A skill missing from a resume is not proof that the candidate lacks it.
		return absent.isEmpty()
				? stated("required_skills", PASS, "Your confirmed resume includes every required skill found.", evidence)
				: stated("required_skills", UNKNOWN, "Not found in your confirmed resume: " + String.join(", ", absent) + ".",
						evidence);
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value;
	}

	private static Check stated(String rule, String result, String reason, String evidence) {
		return new Check(rule, result, true, reason, evidence);
	}

	private static Check notStated(String rule, String reason) {
		return new Check(rule, UNKNOWN, false, reason, null);
	}
}
