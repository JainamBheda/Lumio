package com.lumio.common.matching;

import java.util.List;

/**
 * Eligibility, preferences and compatibility, reported separately. A null score
 * means there was not enough information to compare.
 *
 * <p>{@code label} is STRONG, GOOD or FAIR, or null when the score is below Fair, missing, or the role is
 * outside the candidate's target titles. {@code signals} summarise title, experience and skills fit for a card.
 */
public record MatchAssessment(String eligibility, List<Check> eligibilityChecks, List<Preference> preferenceChecks,
		Integer score, List<ScoreComponent> scoreBreakdown, List<String> missingData, List<String> matchedSkills,
		List<String> missingSkills, List<SkillEvidence> skillEvidence, String explanation, String scoreVersion,
		String label, Signals signals) {

	/** {@code stated} is false when the listing sets no such requirement. */
	public record Check(String rule, String result, boolean stated, String reason, String evidence) { }

	public record Preference(String preference, String result, String reason) { }

	public record ScoreComponent(String name, int weight, int percent) { }

	public record SkillEvidence(String skill, String jobEvidence, String candidateEvidence) { }

	/** {@code fit} is STRONG, PARTIAL, WEAK or OFF_TARGET, or UNKNOWN without target titles. */
	public record TitleSignal(String fit, String target, String detail) { }

	/** {@code fit} is MEETS, CLOSE, BELOW, ABOVE or UNKNOWN. Years asked come from the listing. */
	public record ExperienceSignal(String fit, Integer askedMinYears, Integer askedMaxYears, Integer candidateMonths,
			String detail) { }

	/** {@code matched} of {@code total} skills the listing names; {@code fit} is STRONG, PARTIAL, WEAK or UNKNOWN. */
	public record SkillsSignal(String fit, int matched, int total, String detail) { }

	public record Signals(TitleSignal title, ExperienceSignal experience, SkillsSignal skills) {

		public static Signals unknown() {
			return new Signals(new TitleSignal("UNKNOWN", null, "Add the job titles you want to compare titles."),
					new ExperienceSignal("UNKNOWN", null, null, null, "Experience could not be compared."),
					new SkillsSignal("UNKNOWN", 0, 0, "Skills could not be compared."));
		}
	}

	public MatchAssessment {
		signals = signals == null ? Signals.unknown() : signals;
	}

	/** An assessment from before labels and signals existed. */
	public MatchAssessment(String eligibility, List<Check> eligibilityChecks, List<Preference> preferenceChecks,
			Integer score, List<ScoreComponent> scoreBreakdown, List<String> missingData, List<String> matchedSkills,
			List<String> missingSkills, List<SkillEvidence> skillEvidence, String explanation, String scoreVersion) {
		this(eligibility, eligibilityChecks, preferenceChecks, score, scoreBreakdown, missingData, matchedSkills,
				missingSkills, skillEvidence, explanation, scoreVersion, null, null);
	}

	public static MatchAssessment unavailable(String version) {
		return new MatchAssessment("INSUFFICIENT_DATA", List.of(), List.of(), null, List.of(), List.of(), List.of(),
				List.of(), List.of(), "No candidate-specific match estimate is available.", version);
	}
}
