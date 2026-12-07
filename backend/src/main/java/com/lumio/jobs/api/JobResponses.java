package com.lumio.jobs.api;
import com.lumio.common.matching.MatchAssessment;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
public final class JobResponses {
	private JobResponses() { }
	/** {@code matchLabel} is STRONG, GOOD or FAIR, or null below Fair; {@code signals} summarise the fit for a card. */
	public record JobCard(UUID id, String title, String company, String location, String workMode,
			String employmentType, String source, String sourceUrl, String applyUrl, Instant publishedAt,
			Instant firstSeenAt, Instant lastVerifiedAt, String status, boolean saved, String eligibility, Integer compatibilityScore,
			String compatibilityExplanation, List<String> matchedSkills, List<String> missingSkills,
			List<MatchAssessment.Check> eligibilityChecks, List<MatchAssessment.Preference> preferenceChecks,
			List<MatchAssessment.ScoreComponent> scoreBreakdown, List<String> missingData,
			List<MatchAssessment.SkillEvidence> skillEvidence, String scoreVersion, String matchLabel,
			MatchAssessment.Signals signals) {

		public JobCard {
			signals = signals == null ? MatchAssessment.Signals.unknown() : signals;
		}

		/** A card without a candidate-specific match. */
		public JobCard(UUID id, String title, String company, String location, String workMode,
				String employmentType, String source, String sourceUrl, String applyUrl, Instant publishedAt,
				Instant firstSeenAt, Instant lastVerifiedAt, String status, boolean saved, String eligibility, Integer compatibilityScore,
				String compatibilityExplanation, List<String> matchedSkills, List<String> missingSkills,
				List<MatchAssessment.Check> eligibilityChecks, List<MatchAssessment.Preference> preferenceChecks,
				List<MatchAssessment.ScoreComponent> scoreBreakdown, List<String> missingData,
				List<MatchAssessment.SkillEvidence> skillEvidence, String scoreVersion) {
			this(id, title, company, location, workMode, employmentType, source, sourceUrl, applyUrl, publishedAt,
					firstSeenAt, lastVerifiedAt, status, saved, eligibility, compatibilityScore, compatibilityExplanation,
					matchedSkills, missingSkills, eligibilityChecks, preferenceChecks, scoreBreakdown, missingData,
					skillEvidence, scoreVersion, null, null);
		}
	}
	public record JobDetail(JobCard job, String description, String compensation) { }
}
