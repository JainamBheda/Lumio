package com.lumio.jobs.api;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.jobs.infrastructure.JobRepository;
import com.lumio.jobs.infrastructure.JobSourceRepository;
import com.lumio.jobs.infrastructure.JobEntity;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import org.springframework.http.HttpStatus;

@Service
public class JobCatalogService {
	private final org.springframework.jdbc.core.JdbcTemplate jdbc; private final JobRepository jobs; private final CompanyDirectoryService companies; private final JobSourceRepository sources;
	private final com.lumio.company.api.CompanyInfoService info;
	public JobCatalogService(JobRepository jobs, CompanyDirectoryService companies, JobSourceRepository sources, org.springframework.jdbc.core.JdbcTemplate jdbc,
			com.lumio.company.api.CompanyInfoService info) { this.jdbc=jdbc; this.jobs=jobs; this.companies=companies; this.sources=sources; this.info=info; }
	@Transactional(readOnly=true)
	public JobResponses.JobDetail get(UUID id, UUID owner) {
		JobEntity job=jobs.findVisibleById(id, owner).orElseThrow(JobCatalogService::notFound);
		var source=sources.findById(job.sourceId()).orElseThrow(JobCatalogService::notFound);
		var none=com.lumio.common.matching.MatchAssessment.unavailable("match-v4");
		var card=new JobResponses.JobCard(job.id(), job.title(), companies.name(job.companyId()), job.location(), job.workMode(), job.employmentType(),
			source.provider().name(), job.sourceUrl(), job.applyUrl(), job.publishedAt(), job.firstSeenAt(), job.lastVerifiedAt(), job.status(), false,
			none.eligibility(), none.score(), none.explanation(), none.matchedSkills(), none.missingSkills(),
			none.eligibilityChecks(), none.preferenceChecks(), none.scoreBreakdown(), none.missingData(), none.skillEvidence(), none.scoreVersion(),
			job.companyId(), !info.withLogo(java.util.List.of(job.companyId())).isEmpty());
		return new JobResponses.JobDetail(card, job.description(), job.compensation(), info.facts(job.companyId()).orElse(null), null);
	}
	/** Skill names stored for a listing the viewer may see. */
	@Transactional(readOnly=true)
	public java.util.List<String> skills(UUID id, UUID owner) {
		jobs.findVisibleById(id, owner).orElseThrow(JobCatalogService::notFound);
		return jdbc.queryForList("SELECT skill FROM job_skills WHERE job_id=? ORDER BY skill", String.class, id);
	}
	private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND.value(), ErrorCodes.RESOURCE_NOT_FOUND, "Job not found", "The requested job is unavailable."); }
}
