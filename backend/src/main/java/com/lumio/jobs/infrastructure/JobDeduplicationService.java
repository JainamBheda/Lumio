package com.lumio.jobs.infrastructure;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import com.lumio.jobs.domain.JobNormalizationService.NormalizedJob;
import com.lumio.jobs.domain.JobNormalizationService;

/** Applies the identity hierarchy without merging records on title alone. */
@Service
public class JobDeduplicationService {
	private static final Logger log = LoggerFactory.getLogger(JobDeduplicationService.class);
	private final JobRepository jobs;
	private final JobSourceReferenceRepository references;
	private final JobNormalizationService normalization;
	public JobDeduplicationService(JobRepository jobs, JobSourceReferenceRepository references, JobNormalizationService normalization) {
		this.jobs = jobs; this.references = references; this.normalization = normalization;
	}

	public Decision decide(UUID sourceId, String externalId, NormalizedJob incoming) {
		Optional<JobSourceReferenceEntity> strong = references.findBySourceIdAndExternalId(sourceId, externalId);
		if (strong.isPresent()) return new Decision(Action.MERGE, strong.get().jobId(), "SOURCE_EXTERNAL_ID");

		if (incoming.canonicalUrl() != null) {
			Map<UUID, JobEntity> byUrl = new LinkedHashMap<>();
			for (JobSourceReferenceEntity ref : references.findByCanonicalUrlAndStatus(incoming.canonicalUrl(), "ACTIVE"))
				jobs.findById(ref.jobId()).filter(JobDeduplicationService::isPublic).ifPresent(job -> byUrl.put(job.id(), job));
			// Legacy rows have no canonical URL until their first post-migration refresh.
			for (JobSourceReferenceEntity ref : references.findByCanonicalUrlIsNullAndStatus("ACTIVE")) {
				if (incoming.canonicalUrl().equals(normalization.normalizeUrl(ref.originalUrl())))
					jobs.findById(ref.jobId()).filter(JobDeduplicationService::isPublic).ifPresent(job -> byUrl.put(job.id(), job));
			}
			if (byUrl.size() == 1) {
				JobEntity candidate = byUrl.values().iterator().next();
				if (conflicts(candidate, incoming)) return review("CANONICAL_URL_CONFLICT", candidate);
				return new Decision(Action.MERGE, candidate.id(), "CANONICAL_URL");
			}
			if (byUrl.size() > 1) return review("CANONICAL_URL_AMBIGUOUS", byUrl.values().iterator().next());
		}

		if (incoming.contentFingerprint() != null) {
			List<JobEntity> matches = jobs.findByContentFingerprintAndStatusAndDeduplicationStatus(incoming.contentFingerprint(), "ACTIVE", "CONFIRMED")
				.stream().filter(JobDeduplicationService::isPublic).toList();
			if (matches.size() == 1 && !conflicts(matches.get(0), incoming))
				return new Decision(Action.MERGE, matches.get(0).id(), "CONTENT_FINGERPRINT");
			if (matches.size() > 1) return review("CONTENT_FINGERPRINT_AMBIGUOUS", matches.get(0));
		}

		List<JobEntity> titleCandidates = incoming.normalizedTitle().isBlank() ? List.of()
			: jobs.findByNormalizedTitleAndStatusAndDeduplicationStatus(incoming.normalizedTitle(), "ACTIVE", "CONFIRMED");
		for (JobEntity candidate : titleCandidates.stream().filter(JobDeduplicationService::isPublic).toList()) {
			// A provider that gives two postings separate ids is describing two openings.
			if (candidate.sourceId().equals(sourceId)) continue;
			boolean sameCompany = candidate.normalizedCompany().equals(incoming.normalizedCompany());
			boolean locationConflict = bothPresent(candidate.normalizedLocation(), incoming.normalizedLocation())
				&& !candidate.normalizedLocation().equals(incoming.normalizedLocation());
			boolean sameDescriptionAcrossCompanies = !sameCompany && !candidate.normalizedDescription().isBlank()
				&& candidate.normalizedDescription().equalsIgnoreCase(incoming.description());
			if ((sameCompany && locationConflict) || (sameCompany && incoming.contentFingerprint() == null)
				|| sameDescriptionAcrossCompanies)
				return review(sameDescriptionAcrossCompanies ? "SIMILAR_CONTENT_COMPANY_CONFLICT" : "INCOMPLETE_OR_LOCATION_CONFLICT", candidate);
		}
		return new Decision(Action.CREATE, null, "NO_RELIABLE_MATCH");
	}

	/** Candidate-submitted listings are private and never take part in provider deduplication. */
	private static boolean isPublic(JobEntity job) { return job.ownerUserId() == null; }

	private Decision review(String reason, JobEntity candidate) {
		log.info("Job deduplication requires review (reason={}, candidateJobId={})", reason, candidate.id());
		return new Decision(Action.NEEDS_REVIEW, null, reason);
	}
	private static boolean conflicts(JobEntity candidate, NormalizedJob incoming) {
		if (!"CONFIRMED".equals(candidate.deduplicationStatus())) return true;
		if (!candidate.normalizedCompany().equals(incoming.normalizedCompany())) return true;
		if (!candidate.normalizedTitle().equals(incoming.normalizedTitle())) return true;
		return bothPresent(candidate.normalizedLocation(), incoming.normalizedLocation())
			&& !candidate.normalizedLocation().equals(incoming.normalizedLocation());
	}
	private static boolean bothPresent(String left, String right) { return left != null && !left.isBlank() && right != null && !right.isBlank(); }
	public enum Action { CREATE, MERGE, NEEDS_REVIEW }
	public record Decision(Action action, UUID canonicalJobId, String evidence) { }
}
