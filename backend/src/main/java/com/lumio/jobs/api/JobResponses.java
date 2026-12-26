package com.lumio.jobs.api;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.company.api.CompanyInfoService.CompanyFacts;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
public final class JobResponses {
	private JobResponses() { }
	/**
	 * {@code matchLabel} is STRONG, GOOD or FAIR, or null below Fair; {@code signals} summarise the fit for a card.
	 * {@code companyLogo} says whether {@code /api/v1/companies/{companyId}/logo} has the employer's logo.
	 */
	public record JobCard(UUID id, String title, String company, String location, String workMode,
			String employmentType, String source, String sourceUrl, String applyUrl, Instant publishedAt,
			Instant firstSeenAt, Instant lastVerifiedAt, String status, boolean saved, String eligibility, Integer compatibilityScore,
			String compatibilityExplanation, List<String> matchedSkills, List<String> missingSkills,
			List<MatchAssessment.Check> eligibilityChecks, List<MatchAssessment.Preference> preferenceChecks,
			List<MatchAssessment.ScoreComponent> scoreBreakdown, List<String> missingData,
			List<MatchAssessment.SkillEvidence> skillEvidence, String scoreVersion, String matchLabel,
			MatchAssessment.Signals signals, UUID companyId, boolean companyLogo) {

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
				List<MatchAssessment.SkillEvidence> skillEvidence, String scoreVersion, UUID companyId, boolean companyLogo) {
			this(id, title, company, location, workMode, employmentType, source, sourceUrl, applyUrl, publishedAt,
					firstSeenAt, lastVerifiedAt, status, saved, eligibility, compatibilityScore, compatibilityExplanation,
					matchedSkills, missingSkills, eligibilityChecks, preferenceChecks, scoreBreakdown, missingData,
					skillEvidence, scoreVersion, null, null, companyId, companyLogo);
		}
	}
	/** {@code company} holds the employer's website and Wikidata facts, or is null when none are known. */
	/**
	 * {@code hasContact}: the employer has a published address this reader may write to; null where it wasn't looked up.
	 */
	public record JobDetail(JobCard job, String description, String compensation, CompanyFacts company, Boolean hasContact) { }
}
