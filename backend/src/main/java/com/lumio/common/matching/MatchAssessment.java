package com.lumio.common.matching;

import java.util.List;

/**
 * Eligibility, preferences and compatibility, reported separately. A null score
 * means there was not enough information to compare.
 */
public record MatchAssessment(String eligibility, List<Check> eligibilityChecks, List<Preference> preferenceChecks,
		Integer score, List<ScoreComponent> scoreBreakdown, List<String> missingData, List<String> matchedSkills,
		List<String> missingSkills, List<SkillEvidence> skillEvidence, String explanation, String scoreVersion) {

	/** {@code stated} is false when the listing sets no such requirement. */
	public record Check(String rule, String result, boolean stated, String reason, String evidence) { }

	public record Preference(String preference, String result, String reason) { }

	public record ScoreComponent(String name, int weight, int percent) { }

	public record SkillEvidence(String skill, String jobEvidence, String candidateEvidence) { }

	public static MatchAssessment unavailable(String version) {
		return new MatchAssessment("INSUFFICIENT_DATA", List.of(), List.of(), null, List.of(), List.of(), List.of(),
				List.of(), List.of(), "No candidate-specific match estimate is available.", version);
	}
}
