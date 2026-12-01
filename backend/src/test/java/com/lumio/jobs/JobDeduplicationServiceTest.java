package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.lumio.jobs.domain.JobNormalizationService;
import com.lumio.jobs.infrastructure.JobDeduplicationService;
import com.lumio.jobs.infrastructure.JobEntity;
import com.lumio.jobs.infrastructure.JobRepository;
import com.lumio.jobs.infrastructure.JobSourceReferenceRepository;
import static org.mockito.Mockito.mock;

class JobDeduplicationServiceTest {
	private final JobRepository jobs = mock(JobRepository.class);
	private final JobSourceReferenceRepository references = mock(JobSourceReferenceRepository.class);
	private final JobNormalizationService normalization = new JobNormalizationService();
	private JobDeduplicationService deduplication;
	private final UUID companyId = UUID.randomUUID();
	private final UUID sourceId = UUID.randomUUID();
	private final UUID jobId = UUID.randomUUID();

	@BeforeEach void setUp() { deduplication = new JobDeduplicationService(jobs, references, normalization); }

	@Test
	void sourceAndExternalIdIsTheStrongestIdentity() {
		var ref = new com.lumio.jobs.infrastructure.JobSourceReferenceEntity(UUID.randomUUID(), jobId, sourceId,
			"listing-1", "https://source.example/jobs/1", null, null, Instant.EPOCH);
		when(references.findBySourceIdAndExternalId(sourceId, "listing-1")).thenReturn(Optional.of(ref));
		var result = deduplication.decide(sourceId, "listing-1",
			normalization.normalize("Different title", "Other Company", "Elsewhere", "Different description", "https://elsewhere.example/1"));
		assertThat(result.action()).isEqualTo(JobDeduplicationService.Action.MERGE);
		assertThat(result.canonicalJobId()).isEqualTo(jobId);
		assertThat(result.evidence()).isEqualTo("SOURCE_EXTERNAL_ID");
	}

	@Test
	void matchingCanonicalUrlMergesWhenCompanyAndLocationDoNotConflict() {
		var candidate = candidate("Acme", "Backend Engineer", "Remote", "Build services", "https://jobs.example/role");
		var ref = new com.lumio.jobs.infrastructure.JobSourceReferenceEntity(UUID.randomUUID(), jobId, UUID.randomUUID(),
			"other-id", "https://jobs.example/role?utm_source=x", "https://jobs.example/role", null, Instant.EPOCH);
		when(references.findByCanonicalUrlAndStatus("https://jobs.example/role", "ACTIVE")).thenReturn(List.of(ref));
		when(references.findByCanonicalUrlIsNullAndStatus("ACTIVE")).thenReturn(List.of());
		when(jobs.findById(jobId)).thenReturn(Optional.of(candidate));
		var result = deduplication.decide(sourceId, "new-id",
			normalization.normalize("Backend Engineer", "Acme, Inc.", "Remote", "Build services", "https://jobs.example/role?ref=x"));
		assertThat(result.action()).isEqualTo(JobDeduplicationService.Action.MERGE);
		assertThat(result.canonicalJobId()).isEqualTo(jobId);
		assertThat(result.evidence()).isEqualTo("CANONICAL_URL");
	}

	@Test
	void companyConflictOnSameUrlIsStoredForReview() {
		var candidate = candidate("Acme", "Analyst", "Remote", "Build services", "https://jobs.example/role");
		var ref = new com.lumio.jobs.infrastructure.JobSourceReferenceEntity(UUID.randomUUID(), jobId, UUID.randomUUID(),
			"other-id", "https://jobs.example/role", "https://jobs.example/role", null, Instant.EPOCH);
		when(references.findByCanonicalUrlAndStatus("https://jobs.example/role", "ACTIVE")).thenReturn(List.of(ref));
		when(references.findByCanonicalUrlIsNullAndStatus("ACTIVE")).thenReturn(List.of());
		when(jobs.findById(jobId)).thenReturn(Optional.of(candidate));
		var result = deduplication.decide(sourceId, "new-id",
			normalization.normalize("Analyst", "Other Co", "Remote", "Build services", "https://jobs.example/role"));
		assertThat(result.action()).isEqualTo(JobDeduplicationService.Action.NEEDS_REVIEW);
	}

	@Test
	void identicalContentFingerprintMergesAndSameTitleFromAnotherCompanyDoesNot() {
		var candidate = candidate("Acme", "Backend Engineer", "Remote", "Build reliable systems", "https://jobs.example/old");
		var same = normalization.normalize("Backend Engineer", "ACME Inc", "Remote", "Build reliable systems", "https://jobs.example/new");
		when(jobs.findByContentFingerprintAndStatusAndDeduplicationStatus(same.contentFingerprint(), "ACTIVE", "CONFIRMED")).thenReturn(List.of(candidate));
		assertThat(deduplication.decide(sourceId, "x", same).action()).isEqualTo(JobDeduplicationService.Action.MERGE);

		var otherCompany = normalization.normalize("Backend Engineer", "Different Co", "Remote", "Another description", "https://jobs.example/third");
		when(jobs.findByNormalizedTitleAndStatusAndDeduplicationStatus("backend engineer", "ACTIVE", "CONFIRMED")).thenReturn(List.of(candidate));
		assertThat(deduplication.decide(sourceId, "y", otherCompany).action()).isEqualTo(JobDeduplicationService.Action.CREATE);
	}

	@Test
	void sameCompanyTitleWithDifferentLocationsNeedsReview() {
		var candidate = candidate("Acme", "Backend Engineer", "New York", "Build services", "https://jobs.example/old");
		var incoming = normalization.normalize("Backend Engineer", "Acme", "London", "Build services", "https://jobs.example/new");
		when(jobs.findByNormalizedTitleAndStatusAndDeduplicationStatus("backend engineer", "ACTIVE", "CONFIRMED")).thenReturn(List.of(candidate));
		assertThat(deduplication.decide(sourceId, "y", incoming).action()).isEqualTo(JobDeduplicationService.Action.NEEDS_REVIEW);
	}

	@Test
	void similarDescriptionAcrossCompaniesRequiresReviewAndDifferentRolesAreNotMerged() {
		var candidate = candidate("Acme", "Backend Engineer", "Remote", "Build reliable services", "https://jobs.example/old");
		var otherCompany = normalization.normalize("Backend Engineer", "Other Co", "Remote", "Build reliable services", "https://jobs.example/new");
		when(jobs.findByNormalizedTitleAndStatusAndDeduplicationStatus("backend engineer", "ACTIVE", "CONFIRMED")).thenReturn(List.of(candidate));
		assertThat(deduplication.decide(sourceId, "other-company", otherCompany).action()).isEqualTo(JobDeduplicationService.Action.NEEDS_REVIEW);

		var differentRole = normalization.normalize("Platform Engineer", "Acme", "Remote", "Build reliable services", "https://jobs.example/platform");
		assertThat(deduplication.decide(sourceId, "different-role", differentRole).action()).isEqualTo(JobDeduplicationService.Action.CREATE);
	}

	@Test
	void incompleteSameCompanyListingIsRetainedForReviewInsteadOfMerged() {
		var candidate = candidate("Acme", "Backend Engineer", "Remote", "Build reliable services", "https://jobs.example/old");
		var incomplete = normalization.normalize("Backend Engineer", "Acme", "Remote", "", "https://jobs.example/new");
		when(jobs.findByNormalizedTitleAndStatusAndDeduplicationStatus("backend engineer", "ACTIVE", "CONFIRMED")).thenReturn(List.of(candidate));
		assertThat(deduplication.decide(sourceId, "incomplete", incomplete).action()).isEqualTo(JobDeduplicationService.Action.NEEDS_REVIEW);
	}

	private JobEntity candidate(String company, String title, String location, String description, String url) {
		var normalized = normalization.normalize(title, company, location, description, url);
		return new JobEntity(jobId, companyId, UUID.randomUUID(), "old-id", title, location, "REMOTE", "FULL_TIME",
			description, url, url, null, Instant.EPOCH, normalized, "CONFIRMED");
	}
}
