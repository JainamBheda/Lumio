package com.lumio.jobs.api;
import com.lumio.common.matching.MatchAssessment;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
public final class JobResponses {
	private JobResponses() { }
	public record JobCard(UUID id, String title, String company, String location, String workMode,
			String employmentType, String source, String sourceUrl, String applyUrl, Instant publishedAt,
			Instant firstSeenAt, Instant lastVerifiedAt, String status, boolean saved, String eligibility, Integer compatibilityScore,
			String compatibilityExplanation, List<String> matchedSkills, List<String> missingSkills,
			List<MatchAssessment.Check> eligibilityChecks, List<MatchAssessment.Preference> preferenceChecks,
			List<MatchAssessment.ScoreComponent> scoreBreakdown, List<String> missingData,
			List<MatchAssessment.SkillEvidence> skillEvidence, String scoreVersion) { }
	public record JobDetail(JobCard job, String description, String compensation) { }
}
