package com.lumio.jobs.api;

import java.io.IOException;
import java.net.URI;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.domain.SourceHealthRules;
import com.lumio.jobs.infrastructure.JobIngestionService;
import com.lumio.jobs.infrastructure.JobRepository;
import com.lumio.jobs.infrastructure.JobSourceEntity;
import com.lumio.jobs.infrastructure.JobSourceRepository;
import com.lumio.jobs.infrastructure.ProviderException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Operator management of public job board sources. Every change is audited. */
@Service
public class JobSourceOperationsService {

	private static final String REGISTRY = "job-source-registry.json";
	private static final Logger log = LoggerFactory.getLogger(JobSourceOperationsService.class);

	/** Audit actor for approvals that come from the operator's provider setting rather than a click. */
	public static final String PROVIDER_SETTING_ACTOR = "setting:LUMIO_JOB_APPROVED_PROVIDERS";

	private final Set<JobSourceType> approvedProviders;
	private final JobSourceRepository sources;
	private final CompanyDirectoryService companies;
	private final JobIngestionService ingestion;
	private final JobRepository jobs;
	private final JdbcTemplate jdbc;
	private final ObjectMapper mapper;
	private final IngestionOperations runs;

	public JobSourceOperationsService(JobSourceRepository sources, CompanyDirectoryService companies,
			JobIngestionService ingestion, JobRepository jobs, JdbcTemplate jdbc, ObjectMapper mapper,
			IngestionOperations runs, @Value("${lumio.jobs.approved-providers:}") String approvedProviders) {
		this.approvedProviders = parseProviders(approvedProviders);
		this.runs = runs;
		this.sources = sources;
		this.companies = companies;
		this.ingestion = ingestion;
		this.jobs = jobs;
		this.jdbc = jdbc;
		this.mapper = mapper;
	}

	@Transactional(readOnly = true)
	public List<SourceHealth> list() {
		return health(sources.findByProviderNotOrderByCreatedAtDesc(JobSourceType.USER_SUBMITTED));
	}

	@Transactional
	public SourceHealth create(String actor, SourceRequest request) {
		JobSourceType provider = provider(request.provider());
		String boardId = required(request.boardId(), 180);
		if (provider == JobSourceType.CAREERS_PAGE && webUrl(boardId) == null) {
			throw invalid("For a careers page, the board identifier is the page address starting with https://.");
		}
		if (sources.findByProviderAndBoardId(provider, boardId).isPresent()) {
			throw new ApiException(409, ErrorCodes.CONFLICT, "Source exists", "That board is already configured.");
		}
		var company = companies.getOrCreate(required(request.company(), 200));
		JobSourceEntity source = new JobSourceEntity(UUID.randomUUID(), company.id(), provider, boardId, false);
		apply(source, request);
		sources.saveAndFlush(source);
		audit(source.id(), actor, "CREATED", provider + " " + boardId);
		if (approvedProviders.contains(provider)) approveBySetting(source);
		return health(source);
	}

	/**
	 * Approves pending sources whose provider the operator approved as a whole through
	 * {@code LUMIO_JOB_APPROVED_PROVIDERS}. A source a person has already reviewed (approved, rejected or
	 * put back to pending) is never touched, so a click in Admin always wins over the setting.
	 *
	 * @return how many sources were approved
	 */
	@Transactional
	public int applyProviderApprovals() {
		if (approvedProviders.isEmpty()) return 0;
		int approved = 0;
		for (JobSourceEntity source : sources.findByProviderNotOrderByCreatedAtDesc(JobSourceType.USER_SUBMITTED)) {
			if (!approvedProviders.contains(source.provider()) || !"PENDING".equals(source.policyStatus())) continue;
			Integer personReviews = jdbc.queryForObject("SELECT count(*) FROM job_source_audit WHERE source_id=? "
					+ "AND action LIKE 'REVIEW\\_%' AND actor<>?", Integer.class, source.id(), PROVIDER_SETTING_ACTOR);
			if (personReviews != null && personReviews > 0) continue;
			approveBySetting(source);
			approved++;
		}
		return approved;
	}

	public Set<JobSourceType> approvedProviders() {
		return approvedProviders;
	}

	private void approveBySetting(JobSourceEntity source) {
		String note = "Approved through the operator's LUMIO_JOB_APPROVED_PROVIDERS setting, which approves every "
				+ source.provider() + " source. Terms record: docs/job-sources.md.";
		source.review("APPROVED", note, null, Instant.now());
		sources.saveAndFlush(source);
		audit(source.id(), PROVIDER_SETTING_ACTOR, "REVIEW_APPROVED", note);
	}

	private static Set<JobSourceType> parseProviders(String value) {
		Set<JobSourceType> result = EnumSet.noneOf(JobSourceType.class);
		for (String name : (value == null ? "" : value).split(",")) {
			if (name.isBlank()) continue;
			try {
				JobSourceType type = JobSourceType.valueOf(name.strip().toUpperCase(Locale.ROOT));
				if (type != JobSourceType.USER_SUBMITTED) result.add(type);
				else log.warn("LUMIO_JOB_APPROVED_PROVIDERS cannot approve USER_SUBMITTED; ignored");
			}
			catch (IllegalArgumentException exception) {
				log.warn("LUMIO_JOB_APPROVED_PROVIDERS names an unknown provider; ignored (value={})", name.strip());
			}
		}
		return Collections.unmodifiableSet(result);
	}

	/** Company name, platform and board identify a source, so they cannot be edited. */
	@Transactional
	public SourceHealth update(String actor, UUID id, SourceRequest request) {
		JobSourceEntity source = source(id);
		apply(source, request);
		audit(id, actor, "UPDATED", "Careers page, website, industry, region filter or schedule changed");
		return health(source);
	}

	/** Records an operator's policy decision. Approval needs a note of what was reviewed. */
	@Transactional
	public SourceHealth review(String actor, UUID id, ReviewRequest request) {
		JobSourceEntity source = source(id);
		String decision = request.decision() == null ? "" : request.decision().toUpperCase(Locale.ROOT);
		if (!List.of("APPROVED", "REJECTED", "PENDING").contains(decision)) throw invalid("Choose a review decision.");
		String note = optional(request.note(), 2000);
		if (decision.equals("APPROVED") && (note == null || note.length() < 20)) {
			throw invalid("Describe which terms you reviewed before approving.");
		}
		source.review(decision, note, optional(request.permittedFields(), 500), Instant.now());
		audit(id, actor, "REVIEW_" + decision, note);
		return health(source);
	}

	/** One request to the provider to confirm the board answers. Nothing is stored from it. */
	public SourceHealth verify(String actor, UUID id) {
		JobSourceEntity source = source(id);
		try {
			int count = ingestion.preview(source.provider(), source.boardId(), source.indiaOnly()).listings().size();
			source.verified(count, Instant.now());
			audit(id, actor, "VERIFIED", count + " postings returned");
		}
		catch (RuntimeException exception) {
			String code = exception instanceof ProviderException ? exception.getMessage() : exception.getClass().getSimpleName();
			source.verificationFailed(code, Instant.now());
			audit(id, actor, "VERIFICATION_FAILED", code);
		}
		return health(sources.save(source));
	}

	@Transactional
	public void setEnabled(String actor, UUID id, boolean enabled) {
		JobSourceEntity source = source(id);
		if (enabled) source.enable();
		else source.disable();
		audit(id, actor, enabled ? "ENABLED" : "DISABLED", null);
	}

	/** Adds verified registry boards that are not configured yet. They stay pending review. */
	@Transactional
	public ImportResult importRegistry(String actor) {
		JsonNode root;
		try (var stream = new ClassPathResource(REGISTRY).getInputStream()) {
			root = mapper.readTree(stream.readAllBytes());
		}
		catch (IOException exception) {
			throw new IllegalStateException("The job source registry could not be read.", exception);
		}
		int added = 0;
		int skipped = 0;
		for (JsonNode entry : root.path("sources")) {
			JobSourceType provider = provider(entry.path("platform").asString(""));
			String boardId = entry.path("boardId").asString("");
			if (!"VERIFIED".equals(entry.path("status").asString(""))
					|| sources.findByProviderAndBoardId(provider, boardId).isPresent()) {
				skipped++;
				continue;
			}
			create(actor, new SourceRequest(entry.path("company").asString(""), provider.name(), boardId,
					entry.path("careersUrl").asString(""), null, null, true, null, null));
			added++;
		}
		return new ImportResult(added, skipped);
	}

	@Transactional(readOnly = true)
	public List<AuditEntry> history(UUID id) {
		return jdbc.query("SELECT actor,action,detail,created_at FROM job_source_audit WHERE source_id=? "
				+ "ORDER BY created_at DESC LIMIT 50",
				(rs, n) -> new AuditEntry(rs.getString(1), rs.getString(2), rs.getString(3), instant(rs.getTimestamp(4))), id);
	}

	@Transactional
	public void record(String actor, UUID id, String action, String detail) {
		audit(id, actor, action, detail);
	}

	/** Public listings held back because they might duplicate another listing. */
	@Transactional(readOnly = true)
	public List<ReviewItem> needsReview() {
		return jobs.findByDeduplicationStatusAndStatusAndOwnerUserIdIsNullOrderByFirstSeenAtDesc("NEEDS_REVIEW", "ACTIVE")
				.stream()
				.map(j -> new ReviewItem(j.id(), j.title(), companies.name(j.companyId()), j.location(), j.sourceUrl(), j.firstSeenAt()))
				.toList();
	}

	@Transactional
	public void approve(UUID jobId) {
		jobs.findById(jobId).filter(j -> j.ownerUserId() == null && "NEEDS_REVIEW".equals(j.deduplicationStatus()))
				.orElseThrow(() -> new ApiException(404, ErrorCodes.NOT_FOUND, "Listing not found",
						"No listing is waiting for review."))
				.approveReview();
	}

	private void apply(JobSourceEntity source, SourceRequest request) {
		int requestsPerMinute = request.requestsPerMinute() == null ? source.requestsPerMinute() : request.requestsPerMinute();
		int intervalSeconds = request.intervalSeconds() == null ? source.ingestionIntervalSeconds() : request.intervalSeconds();
		if (requestsPerMinute < 1 || requestsPerMinute > 600 || intervalSeconds < 3600 || intervalSeconds > 604800) {
			throw invalid("Use 1 to 600 requests a minute and a sync interval between one hour and one week.");
		}
		source.describe(webUrl(request.careersUrl()), request.indiaOnly() == null || request.indiaOnly(),
				requestsPerMinute, intervalSeconds);
		String website = webUrl(request.website());
		String industry = optional(request.industry(), 120);
		if (website != null || industry != null) companies.describe(source.companyId(), website, industry);
	}

	private SourceHealth health(JobSourceEntity source) {
		return health(List.of(source)).get(0);
	}

	/** Listings of a source that are open, and those first seen in the last week. */
	private record ListingCounts(int active, int addedLastWeek) {
		static final ListingCounts NONE = new ListingCounts(0, 0);
	}

	/** The state of many sources, each figure read once for all of them: an operator can have a thousand. */
	private List<SourceHealth> health(List<JobSourceEntity> all) {
		if (all.isEmpty()) return List.of();
		Instant now = Instant.now();
		UUID[] ids = all.stream().map(JobSourceEntity::id).toArray(UUID[]::new);
		var profiles = companies.profiles(all.stream().map(JobSourceEntity::companyId).distinct().toList());
		Map<UUID, ListingCounts> listings = new HashMap<>();
		jdbc.query("SELECT source_id, count(*) FILTER (WHERE status='ACTIVE'), count(*) FILTER (WHERE first_seen_at > ?) "
				+ "FROM job_source_references WHERE source_id = ANY(?) GROUP BY source_id",
				(RowCallbackHandler) rs -> listings.put(rs.getObject(1, UUID.class), new ListingCounts(rs.getInt(2), rs.getInt(3))),
				Timestamp.from(now.minusSeconds(7 * 86_400L)), ids);
		Map<UUID, LastRun> latest = new HashMap<>();
		jdbc.query("SELECT DISTINCT ON (source_id) source_id,id,status,discovered,created,updated,closed,skipped,failed,"
				+ "duration_ms,rate_limit_responses,completed_at,error_summary FROM ingestion_runs WHERE source_id = ANY(?) "
				+ "ORDER BY source_id, created_at DESC",
				(RowCallbackHandler) rs -> latest.put(rs.getObject("source_id", UUID.class), lastRun(rs)), (Object) ids);
		Map<UUID, Instant> successes = new HashMap<>();
		jdbc.query("SELECT source_id, max(completed_at) FROM ingestion_runs WHERE source_id = ANY(?) AND status='COMPLETED' "
				+ "GROUP BY source_id", (RowCallbackHandler) rs -> successes.put(rs.getObject(1, UUID.class),
						instant(rs.getTimestamp(2))), (Object) ids);
		Map<UUID, Integer> failures = runs.consecutiveFailures(List.of(ids));
		return all.stream().map(source -> health(source, profiles.getOrDefault(source.companyId(),
				new CompanyDirectoryService.CompanyProfile("Unknown company", null, null)),
				listings.getOrDefault(source.id(), ListingCounts.NONE), latest.get(source.id()), successes.get(source.id()),
				failures.getOrDefault(source.id(), 0), now)).toList();
	}

	private static SourceHealth health(JobSourceEntity source, CompanyDirectoryService.CompanyProfile company,
			ListingCounts listings, LastRun latest, Instant lastSuccess, int failures, Instant now) {
		return new SourceHealth(source.id(), company.name(), company.website(), company.industry(), source.careersUrl(),
				source.provider().name(), source.boardId(), source.enabled(), source.termsReviewed(), source.indiaOnly(),
				source.policyStatus(), source.policyNote(), source.permittedFields(), source.termsReviewedAt(),
				source.verificationStatus(), source.lastVerifiedAt(), source.lastVerifiedCount(), source.requestsPerMinute(),
				source.ingestionIntervalSeconds(), source.lastSyncedAt(), lastSuccess, source.lastError(),
				listings.active(), latest,
				SourceHealthRules.health(source.enabled(), source.termsReviewed(), latest != null, failures, lastSuccess,
						source.ingestionIntervalSeconds(), now).name(),
				failures, listings.addedLastWeek(), nextSync(source, failures, latest == null ? null : latest.completedAt(), now));
	}

	/** When the scheduler will next pick the source up, matching its backoff; null if it never will. */
	private static Instant nextSync(JobSourceEntity source, int failures, Instant lastAttempt, Instant now) {
		if (!source.enabled() || !source.termsReviewed()) return null;
		Instant due = failures > 0 && lastAttempt != null
				? lastAttempt.plusSeconds(SourceHealthRules.effectiveIntervalSeconds(source.ingestionIntervalSeconds(), failures))
				: source.lastSyncedAt() == null ? now : source.lastSyncedAt().plusSeconds(source.ingestionIntervalSeconds());
		return due.isBefore(now) ? now : due;
	}

	private static LastRun lastRun(ResultSet rs) throws SQLException {
		return new LastRun(rs.getObject("id", UUID.class), rs.getString("status"), rs.getInt("discovered"),
				rs.getInt("created"), rs.getInt("updated"), rs.getInt("closed"), rs.getInt("skipped"), rs.getInt("failed"),
				(Long) rs.getObject("duration_ms"), rs.getInt("rate_limit_responses"),
				instant(rs.getTimestamp("completed_at")), rs.getString("error_summary"));
	}

	private void audit(UUID sourceId, String actor, String action, String detail) {
		jdbc.update("INSERT INTO job_source_audit(source_id,actor,action,detail,created_at) VALUES (?,?,?,?,?)",
				sourceId, actor, action, detail == null || detail.length() <= 1000 ? detail : detail.substring(0, 1000),
				Timestamp.from(Instant.now()));
	}

	private JobSourceEntity source(UUID id) {
		return sources.findById(id).filter(s -> s.provider() != JobSourceType.USER_SUBMITTED)
				.orElseThrow(() -> new ApiException(404, ErrorCodes.NOT_FOUND, "Source not found", "Job source not found."));
	}

	private static JobSourceType provider(String value) {
		try {
			JobSourceType type = JobSourceType.valueOf(value == null ? "" : value.strip().toUpperCase(Locale.ROOT));
			if (type != JobSourceType.USER_SUBMITTED) return type;
		}
		catch (IllegalArgumentException exception) {
			// Reported below.
		}
		throw invalid("Choose a supported platform, feed or a careers page.");
	}

	private static String required(String value, int max) {
		String result = optional(value, max);
		if (result == null) throw invalid("Company and board identifier are required.");
		return result;
	}

	private static String optional(String value, int max) {
		if (value == null || value.isBlank()) return null;
		if (value.strip().length() > max) throw invalid("A value is too long.");
		return value.strip();
	}

	private static String webUrl(String value) {
		String url = optional(value, 2048);
		if (url == null) return null;
		try {
			URI uri = URI.create(url);
			if (uri.getHost() != null && uri.getUserInfo() == null
					&& List.of("http", "https").contains(String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT))) {
				return url;
			}
		}
		catch (IllegalArgumentException exception) {
			// Reported below.
		}
		throw invalid("Enter a web address starting with http or https.");
	}

	private static Instant instant(Timestamp value) {
		return value == null ? null : value.toInstant();
	}

	private static ApiException invalid(String detail) {
		return new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid source", detail);
	}

	public record SourceRequest(String company, String provider, String boardId, String careersUrl, String website,
			String industry, Boolean indiaOnly, Integer requestsPerMinute, Integer intervalSeconds) { }

	public record ReviewRequest(String decision, String note, String permittedFields) { }

	public record LastRun(UUID id, String status, int discovered, int created, int updated, int closed, int skipped,
			int failed, Long durationMs, int rateLimitResponses, Instant completedAt, String errorSummary) { }

	public record SourceHealth(UUID id, String company, String website, String industry, String careersUrl,
			String provider, String boardId, boolean enabled, boolean termsReviewed, boolean indiaOnly,
			String policyStatus, String policyNote, String permittedFields, Instant termsReviewedAt,
			String verificationStatus, Instant lastVerifiedAt, Integer lastVerifiedCount, int requestsPerMinute,
			int intervalSeconds, Instant lastSyncedAt, Instant lastSuccessfulRunAt, String lastError, int activeJobs,
			LastRun lastRun, String health, int consecutiveFailures, int jobsAddedLast7Days, Instant nextSyncAt) { }

	public record ImportResult(int added, int skipped) { }

	public record AuditEntry(String actor, String action, String detail, Instant createdAt) { }

	public record ReviewItem(UUID id, String title, String company, String location, String sourceUrl, Instant firstSeenAt) { }
}
