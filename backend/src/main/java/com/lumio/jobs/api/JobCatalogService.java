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
	private final JobRepository jobs; private final CompanyDirectoryService companies; private final JobSourceRepository sources;
	public JobCatalogService(JobRepository jobs, CompanyDirectoryService companies, JobSourceRepository sources) { this.jobs=jobs; this.companies=companies; this.sources=sources; }
	@Transactional(readOnly=true)
	public JobResponses.JobDetail get(UUID id, UUID owner) {
		JobEntity job=jobs.findVisibleById(id, owner).orElseThrow(JobCatalogService::notFound);
		var source=sources.findById(job.sourceId()).orElseThrow(JobCatalogService::notFound);
		var card=new JobResponses.JobCard(job.id(), job.title(), companies.name(job.companyId()), job.location(), job.workMode(), job.employmentType(),
			source.provider().name(), job.sourceUrl(), job.applyUrl(), job.publishedAt(), job.firstSeenAt(), job.lastVerifiedAt(), job.status(), false,
			"INSUFFICIENT_DATA", 0, "No candidate-specific match estimate is available.", java.util.List.of(), java.util.List.of());
		return new JobResponses.JobDetail(card, job.description());
	}
	private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND.value(), ErrorCodes.RESOURCE_NOT_FOUND, "Job not found", "The requested job is unavailable."); }
}
