package com.lumio.jobs.api;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
public final class JobResponses {
	private JobResponses() { }
	public record JobCard(UUID id, String title, String company, String location, String workMode,
			String employmentType, String source, String sourceUrl, String applyUrl, Instant publishedAt,
			Instant firstSeenAt, Instant lastVerifiedAt, String status, boolean saved, String eligibility, int compatibilityScore,
			String compatibilityExplanation, List<String> matchedSkills, List<String> missingSkills) { }
	public record JobDetail(JobCard job, String description) { }
}
