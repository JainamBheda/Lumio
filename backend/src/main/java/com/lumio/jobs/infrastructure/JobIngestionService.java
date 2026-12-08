package com.lumio.jobs.infrastructure;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.jobs.domain.IndiaLocations;
import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobNormalizationService;
import com.lumio.jobs.domain.JobNormalizationService.NormalizedJob;
import com.lumio.jobs.domain.JobSourceType;

/** Syncs only explicitly configured and policy-approved public job boards and feeds. */
@Service
public class JobIngestionService {

	private static final Logger log = LoggerFactory.getLogger(JobIngestionService.class);

	private final Map<JobSourceType, JobSourceAdapter> adapters = new EnumMap<>(JobSourceType.class);
	private final CompanyDirectoryService companies;
	private final JobSourceRepository sources;
	private final JobRepository jobs;
	private final JobSourceReferenceRepository references;
	private final JobNormalizationService normalization;
	private final JobDeduplicationService deduplication;
	private final JobRequirementsIndexer indexer;
	private final TransactionTemplate transaction;

	public JobIngestionService(List<JobSourceAdapter> adapters, CompanyDirectoryService companies,
			JobSourceRepository sources, JobRepository jobs, JobSourceReferenceRepository references,
			JobNormalizationService normalization, JobDeduplicationService deduplication,
			JobRequirementsIndexer indexer, PlatformTransactionManager transactions) {
		adapters.forEach(adapter -> this.adapters.put(adapter.type(), adapter));
		this.companies = companies;
		this.sources = sources;
		this.jobs = jobs;
		this.references = references;
		this.normalization = normalization;
		this.deduplication = deduplication;
		this.indexer = indexer;
		this.transaction = new TransactionTemplate(transactions);
	}

	/** Registers a board that an operator listed as reviewed in {@code LUMIO_JOB_SOURCES}. */
	@Transactional
	public void registerSource(JobSourceType type, String boardId, String companyName) {
		if (boardId.isBlank() || companyName.isBlank() || boardId.length() > 180 || companyName.length() > 200) return;
		var company = companies.getOrCreate(companyName);
		sources.findByProviderAndBoardId(type, boardId)
				.orElseGet(() -> sources.save(new JobSourceEntity(UUID.randomUUID(), company.id(), type, boardId, true)));
	}

	/** Reads a board without storing anything, to confirm the identifier works. */
	public JobSourceAdapter.Fetched preview(JobSourceType type, String boardId) {
		return preview(type, boardId, false);
	}

	/** As {@link #preview(JobSourceType, String)}, for a source limited to openings in India. */
	public JobSourceAdapter.Fetched preview(JobSourceType type, String boardId, boolean indiaOnly) {
		JobSourceAdapter adapter = adapters.get(type);
		if (adapter == null) throw new IllegalArgumentException("This source type is never fetched.");
		return adapter.fetch(boardId, indiaOnly);
	}

	/**
	 * Fetches outside any transaction, then applies the result in one. A failed
	 * fetch changes no listing.
	 */
	public SyncResult syncSource(UUID id) {
		JobSourceEntity source = sources.findById(id).orElseThrow();
		if (!source.enabled() || !source.termsReviewed() || source.provider() == JobSourceType.USER_SUBMITTED) {
			// Disabled or unapproved between scheduling and running: nothing was fetched, so it is not a success.
			return new SyncResult(0, 0, 0, 0, 0, 0, 0, 0, true, "Source is not enabled for ingestion");
		}
		JobSourceAdapter.Fetched fetched;
		try {
			fetched = preview(source.provider(), source.boardId(), source.indiaOnly());
		}
		catch (RuntimeException exception) {
			int rateLimited = exception instanceof ProviderException provider ? provider.rateLimitResponses() : 0;
			String code = exception instanceof ProviderException ? exception.getMessage() : exception.getClass().getSimpleName();
			log.warn("Configured job source fetch failed (provider={}, failure={})", source.provider(), code);
			transaction.executeWithoutResult(status -> sources.findById(id).orElseThrow().failed(code));
			return new SyncResult(0, 0, 0, 0, 0, 1, 0, rateLimited, true, code);
		}
		return transaction.execute(status -> apply(id, fetched));
	}

	/** Records on the source why a sync failed after its fetch, for example while saving listings. */
	public void recordFailure(UUID id, String code) {
		transaction.executeWithoutResult(status -> sources.findById(id).ifPresent(source -> source.failed(code)));
	}

	private SyncResult apply(UUID id, JobSourceAdapter.Fetched fetched) {
		JobSourceEntity source = sources.findById(id).orElseThrow();
		String boardCompany = companies.name(source.companyId());
		Instant now = Instant.now();
		Set<String> seen = new HashSet<>();
		Map<UUID, JobEntity> changed = new LinkedHashMap<>();
		int processed = 0;
		int created = 0;
		int updated = 0;
		int skipped = 0;
		for (JobListing listing : fetched.listings()) {
			boolean outsideRegion = source.indiaOnly() && !IndiaLocations.openToIndia(listing.location(), listing.workMode());
			// A feed names the employer on each listing; one without a name cannot be attributed.
			boolean unnamedEmployer = source.provider().feed() && blank(listing.company());
			if (blank(listing.externalId()) || blank(listing.title()) || !safeUrl(listing.applyUrl()) || outsideRegion
					|| unnamedEmployer) {
				skipped++;
				continue;
			}
			UUID companyId = source.companyId();
			String companyName = boardCompany;
			if (source.provider().feed()) {
				var employer = companies.getOrCreate(clean(listing.company(), 200));
				companyId = employer.id();
				companyName = employer.name();
			}
			processed++;
			String externalId = clean(listing.externalId(), 240);
			seen.add(externalId);
			String title = clean(listing.title(), 240);
			String location = clean(listing.location(), 240);
			String description = normalization.readableDescription(clean(listing.description(), 100_000));
			String originalUrl = safeUrl(listing.sourceUrl()) ? listing.sourceUrl() : listing.applyUrl();
			NormalizedJob normalized = normalization.normalize(title, companyName, location, description, originalUrl);
			var decision = deduplication.decide(source.id(), externalId, normalized);
			JobEntity canonical;
			if (decision.action() == JobDeduplicationService.Action.MERGE) {
				canonical = jobs.findById(decision.canonicalJobId()).orElseThrow();
				if (canonical.sourceId().equals(source.id()) && canonical.externalId().equals(externalId)) {
					canonical.refresh(title, location, listing.workMode(), listing.employmentType(), description,
							listing.applyUrl(), originalUrl, listing.publishedAt(), now, normalized);
					canonical.compensation(clip(listing.compensation(), 300));
					canonical.expiresAt(listing.expiresAt());
					changed.put(canonical.id(), canonical);
					updated++;
				}
				else {
					canonical.markVerified(now);
					skipped++;
				}
			}
			else {
				String status = decision.action() == JobDeduplicationService.Action.NEEDS_REVIEW ? "NEEDS_REVIEW" : "CONFIRMED";
				JobEntity job = new JobEntity(UUID.randomUUID(), companyId, source.id(), externalId, title,
						location, listing.workMode(), listing.employmentType(), description, listing.applyUrl(),
						originalUrl, listing.publishedAt(), now, normalized, status);
				job.compensation(clip(listing.compensation(), 300));
				job.expiresAt(listing.expiresAt());
				canonical = jobs.save(job);
				changed.put(canonical.id(), canonical);
				created++;
			}
			var reference = references.findBySourceIdAndExternalId(source.id(), externalId).orElse(null);
			if (reference == null) {
				references.save(new JobSourceReferenceEntity(UUID.randomUUID(), canonical.id(), source.id(), externalId,
						originalUrl, normalized.canonicalUrl(), listing.publishedAt(), now));
			}
			else {
				reference.refresh(normalized.canonicalUrl(), listing.publishedAt(), now);
			}
		}
		int closed = closeMissing(source, seen);
		source.synced(now);
		jobs.flush();
		changed.values().forEach(job -> indexer.index(job.id(), job.title(), job.location(), job.workMode(),
				job.employmentType(), job.description()));
		return new SyncResult(fetched.listings().size(), processed, created, updated, skipped, 0, closed,
				fetched.rateLimitResponses(), false, null);
	}

	/** A listing closes only when a successful fetch of its board no longer includes it. */
	private int closeMissing(JobSourceEntity source, Set<String> seen) {
		int closed = 0;
		for (var reference : references.findBySourceIdAndStatus(source.id(), "ACTIVE")) {
			if (seen.contains(reference.externalId())) continue;
			reference.close();
			if (references.countByJobIdAndStatus(reference.jobId(), "ACTIVE") == 0) {
				var job = jobs.findById(reference.jobId()).orElse(null);
				if (job != null) {
					job.close();
					closed++;
				}
			}
		}
		return closed;
	}

	public record SyncResult(int discovered, int processed, int created, int updated, int skipped, int failed,
			int closed, int rateLimitResponses, boolean hasFailure, String error) { }

	private static boolean blank(String value) {
		return value == null || value.isBlank();
	}

	private static boolean safeUrl(String value) {
		return value != null && (value.startsWith("https://") || value.startsWith("http://")) && value.length() < 2048;
	}

	private static String clean(String value, int limit) {
		return value == null ? "" : clip(value.strip(), limit);
	}

	private static String clip(String value, int limit) {
		return value == null || value.length() <= limit ? value : value.substring(0, limit);
	}
}
