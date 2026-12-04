package com.lumio.jobs.api;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.jobs.analysis.JobDescriptionAnalysisService;
import com.lumio.jobs.domain.JobNormalizationService;
import com.lumio.jobs.infrastructure.JobEntity;
import com.lumio.jobs.infrastructure.JobRepository;
import com.lumio.jobs.infrastructure.JobRequirementsIndexer;
import com.lumio.jobs.infrastructure.JobSearchRepository;
import com.lumio.jobs.infrastructure.JobSourceEntity;
import com.lumio.jobs.infrastructure.JobSourceReferenceEntity;
import com.lumio.jobs.infrastructure.JobSourceReferenceRepository;
import com.lumio.jobs.infrastructure.JobSourceRepository;
import com.lumio.jobs.infrastructure.SavedJobEntity;
import com.lumio.jobs.infrastructure.SavedJobRepository;
import com.lumio.matching.api.MatchService;
import com.lumio.profile.api.CandidateProfileResponses.ProfileResponse;
import com.lumio.profile.api.CandidateProfileService;

import tools.jackson.databind.JsonNode;

/** Job discovery, saving and private imports for the signed-in candidate. */
@Service
public class CandidateJobsService {

	public static final int MAX_PAGE_SIZE = 50;
	static final int MAX_IMPORTS = 200;
	/** Match-based sorting and filtering read at most this many listings. */
	static final int MATCH_LIMIT = 3_000;

	private final JobRepository jobs;
	private final CompanyDirectoryService companies;
	private final JobSourceRepository sources;
	private final JobSourceReferenceRepository sourceReferences;
	private final SavedJobRepository saved;
	private final AccountIdentityService identity;
	private final CandidateProfileService profiles;
	private final MatchService matching;
	private final JobDescriptionAnalysisService analysis;
	private final JobNormalizationService normalization;
	private final JobSearchRepository search;
	private final JobRequirementsIndexer indexer;

	public CandidateJobsService(JobRepository jobs, CompanyDirectoryService companies, JobSourceRepository sources,
			SavedJobRepository saved, AccountIdentityService identity, CandidateProfileService profiles,
			MatchService matching, JobDescriptionAnalysisService analysis, JobNormalizationService normalization,
			JobSourceReferenceRepository sourceReferences, JobSearchRepository search, JobRequirementsIndexer indexer) {
		this.jobs = jobs;
		this.companies = companies;
		this.sources = sources;
		this.saved = saved;
		this.identity = identity;
		this.profiles = profiles;
		this.matching = matching;
		this.analysis = analysis;
		this.normalization = normalization;
		this.sourceReferences = sourceReferences;
		this.search = search;
		this.indexer = indexer;
	}

	public record SearchRequest(String query, String location, String employmentType, String workMode, String source,
			Integer postedWithinDays, Integer experienceMax, Integer graduationYear, String eligibility, String sort,
			int page, int size) {

		public static SearchRequest firstPage() {
			return new SearchRequest(null, null, null, null, null, null, null, null, null, null, 0, 20);
		}
	}

	/** {@code truncated} is true when match sorting or filtering could not read every listing. */
	public record JobPage(List<JobResponses.JobCard> items, long total, int page, int size, boolean truncated) { }

	@Transactional(readOnly = true)
	public JobPage search(String email, SearchRequest request) {
		UUID owner = identity.requireUserId(email);
		String sort = choice(request.sort(), List.of("NEWEST", "VERIFIED", "TITLE", "BEST_MATCH"), "NEWEST");
		String eligibility = choice(request.eligibility(),
				List.of("ELIGIBLE", "POTENTIALLY_ELIGIBLE", "NOT_ELIGIBLE", "INSUFFICIENT_DATA"), null);
		if (request.page() < 0 || request.page() > 10_000 || request.size() < 1 || request.size() > MAX_PAGE_SIZE) {
			throw invalidSearch();
		}
		String query = blankToNull(request.query(), 200);
		var filter = new JobSearchRepository.Filter(owner, query,
				query == null ? List.of() : companies.idsMatching(query), blankToNull(request.location(), 200),
				blankToNull(request.employmentType(), 32), blankToNull(request.workMode(), 24),
				blankToNull(request.source(), 24),
				request.postedWithinDays() == null ? null
						: Instant.now().minus(Duration.ofDays(Math.max(0, Math.min(3650, request.postedWithinDays())))),
				request.experienceMax(), request.graduationYear());
		Viewer viewer = viewer(email, owner);
		long offset = (long) request.page() * request.size();

		if (eligibility == null && !sort.equals("BEST_MATCH")) {
			var order = JobSearchRepository.Sort.valueOf(sort);
			var ids = search.ids(filter, order, request.size(), offset);
			return new JobPage(cards(load(ids), viewer), search.count(filter), request.page(), request.size(), false);
		}

		// Eligibility and score depend on the candidate, so they are computed here.
		var order = sort.equals("BEST_MATCH") ? JobSearchRepository.Sort.NEWEST : JobSearchRepository.Sort.valueOf(sort);
		List<UUID> ids = search.ids(filter, order, MATCH_LIMIT + 1, 0);
		boolean truncated = ids.size() > MATCH_LIMIT;
		List<JobEntity> candidates = load(truncated ? ids.subList(0, MATCH_LIMIT) : ids);
		Map<UUID, MatchAssessment> fits = new LinkedHashMap<>();
		List<JobEntity> kept = new ArrayList<>();
		for (JobEntity job : candidates) {
			MatchAssessment fit = assess(job, viewer);
			if (eligibility != null && !eligibility.equals(fit.eligibility())) continue;
			fits.put(job.id(), fit);
			kept.add(job);
		}
		if (sort.equals("BEST_MATCH")) {
			// Listings the candidate cannot apply to go last; unscored ones follow scored ones.
			kept.sort(Comparator
					.comparing((JobEntity job) -> fits.get(job.id()).eligibility().equals("NOT_ELIGIBLE"))
					.thenComparing(job -> fits.get(job.id()).score(), Comparator.nullsLast(Comparator.reverseOrder())));
		}
		List<JobEntity> page = kept.stream().skip(offset).limit(request.size()).toList();
		return new JobPage(cards(page, viewer), kept.size(), request.page(), request.size(), truncated);
	}

	@Transactional(readOnly = true)
	public JobResponses.JobDetail detail(String email, UUID id) {
		UUID owner = identity.requireUserId(email);
		JobEntity job = jobs.findVisibleById(id, owner).orElseThrow(CandidateJobsService::notFound);
		return new JobResponses.JobDetail(cards(List.of(job), viewer(email, owner)).get(0), job.description(),
				job.compensation());
	}

	@Transactional(readOnly = true)
	public JobDescriptionAnalysisService.Analysis analyze(String email, UUID id) {
		UUID owner = identity.requireUserId(email);
		JobEntity job = jobs.findVisibleById(id, owner).orElseThrow(CandidateJobsService::notFound);
		return analysis.analyze(job.title(), job.location(), job.employmentType(), job.description());
	}

	@Transactional
	public void save(String email, UUID jobId) {
		UUID owner = identity.requireUserId(email);
		if (jobs.findVisibleById(jobId, owner).filter(j -> "ACTIVE".equals(j.status())).isEmpty()) throw notFound();
		if (!saved.existsByIdUserIdAndIdJobId(owner, jobId)) saved.save(new SavedJobEntity(owner, jobId));
	}

	@Transactional
	public void unsave(String email, UUID jobId) {
		saved.deleteByIdUserIdAndIdJobId(identity.requireUserId(email), jobId);
	}

	/** Includes closed listings, so a saved role never disappears without explanation. */
	@Transactional(readOnly = true)
	public List<JobResponses.JobCard> saved(String email) {
		UUID owner = identity.requireUserId(email);
		List<UUID> ids = saved.findByIdUserIdOrderByCreatedAtDesc(owner).stream().map(SavedJobEntity::jobId).toList();
		List<JobEntity> visible = load(ids).stream()
				.filter(job -> job.ownerUserId() == null || job.ownerUserId().equals(owner)).toList();
		return cards(visible, viewer(email, owner));
	}

	@Transactional
	public JobResponses.JobCard importJob(String email, JobImportRequest request) {
		UUID owner = identity.requireUserId(email);
		if (!safePublicUrl(request.url())) throw invalidImport();
		if (jobs.countByOwnerUserId(owner) >= MAX_IMPORTS) {
			throw new ApiException(429, ErrorCodes.RATE_LIMITED, "Too many imported jobs",
					"You have reached the limit of imported jobs.");
		}
		String title = required(request.title(), 200);
		String companyName = required(request.company(), 180);
		String location = optional(request.location(), 200);
		String description = Objects.requireNonNullElse(optional(request.description(), 12000), "");
		String type = enumValue(request.employmentType(),
				List.of("FULL_TIME", "PART_TIME", "CONTRACT", "INTERNSHIP", "OTHER", "UNKNOWN"));
		String mode = enumValue(request.workMode(), List.of("ONSITE", "HYBRID", "REMOTE", "UNKNOWN"));
		var company = companies.getOrCreate(companyName);
		JobSourceEntity source = sources.save(
				new JobSourceEntity(UUID.randomUUID(), company.id(), owner, owner + "-" + UUID.randomUUID()));
		Instant now = Instant.now();
		var normalized = normalization.normalize(title, companyName, location, description, request.url());
		String externalId = "user-" + UUID.randomUUID();
		JobEntity job = jobs.save(new JobEntity(UUID.randomUUID(), company.id(), source.id(), owner, externalId, title,
				location, mode, type, description, request.url().strip(), request.url().strip(), null, now, normalized,
				"CONFIRMED"));
		sourceReferences.save(new JobSourceReferenceEntity(UUID.randomUUID(), job.id(), source.id(), externalId,
				request.url().strip(), normalized.canonicalUrl(), null, now));
		jobs.flush();
		indexer.index(job.id(), title, location, type, description);
		return cards(List.of(job), viewer(email, owner)).get(0);
	}

	/** Loaded once per request rather than once per listing. */
	private record Viewer(UUID id, CandidateFacts facts, Set<UUID> savedJobs) { }

	private Viewer viewer(String email, UUID owner) {
		Set<UUID> savedIds = saved.findByIdUserIdOrderByCreatedAtDesc(owner).stream().map(SavedJobEntity::jobId)
				.collect(Collectors.toSet());
		return new Viewer(owner, candidateFacts(profiles.get(email), profiles.getVerifiedResumeFacts(email)), savedIds);
	}

	/** Listings in the order of the given ids. */
	private List<JobEntity> load(List<UUID> ids) {
		Map<UUID, JobEntity> found = jobs.findAllById(ids).stream()
				.collect(Collectors.toMap(JobEntity::id, Function.identity()));
		return ids.stream().map(found::get).filter(Objects::nonNull).toList();
	}

	private MatchAssessment assess(JobEntity job, Viewer viewer) {
		var requirements = analysis.analyze(job.title(), job.location(), job.employmentType(), job.description())
				.requirements(job.title(), job.location(), job.workMode(), job.employmentType(), job.description());
		return matching.evaluate(requirements, viewer.facts());
	}

	private List<JobResponses.JobCard> cards(List<JobEntity> page, Viewer viewer) {
		Map<UUID, String> names = companies.names(page.stream().map(JobEntity::companyId).collect(Collectors.toSet()));
		Map<UUID, String> providers = sources.findAllById(page.stream().map(JobEntity::sourceId).collect(Collectors.toSet()))
				.stream().collect(Collectors.toMap(JobSourceEntity::id, source -> source.provider().name()));
		return page.stream().map(job -> {
			MatchAssessment fit = assess(job, viewer);
			return new JobResponses.JobCard(job.id(), job.title(), names.getOrDefault(job.companyId(), "Unknown company"),
					job.location(), job.workMode(), job.employmentType(),
					providers.getOrDefault(job.sourceId(), "Unknown source"), job.sourceUrl(), job.applyUrl(),
					job.publishedAt(), job.firstSeenAt(), job.lastVerifiedAt(), job.status(),
					viewer.savedJobs().contains(job.id()), fit.eligibility(), fit.score(), fit.explanation(),
					fit.matchedSkills(), fit.missingSkills(), fit.eligibilityChecks(), fit.preferenceChecks(),
					fit.scoreBreakdown(), fit.missingData(), fit.skillEvidence(), fit.scoreVersion());
		}).toList();
	}

	/** Only the profile the candidate typed and the resume facts they confirmed take part in matching. */
	private static CandidateFacts candidateFacts(ProfileResponse profile, JsonNode facts) {
		JsonNode data = facts.path("data");
		List<String> applied = new ArrayList<>();
		data.path("experience").forEach(entry -> addText(applied, entry.path("technologies")));
		data.path("projects").forEach(entry -> addText(applied, entry.path("technologies")));
		List<String> listed = new ArrayList<>();
		addText(listed, data.path("skills"));
		boolean hasExperience = !data.path("experience").isEmpty() || !data.path("projects").isEmpty();
		return new CandidateFacts(profile.graduationYear(), profile.degree(), profile.fieldOfStudy(),
				profile.experienceBand(), profile.location(), profile.targetRoles(), profile.employmentTypes(),
				profile.preferredWorkModes(), listed.stream().distinct().limit(100).toList(),
				applied.stream().distinct().limit(100).toList(), hasExperience);
	}

	private static void addText(List<String> into, JsonNode array) {
		array.forEach(node -> {
			if (node.isTextual() && !node.asString().isBlank()) into.add(node.asString().strip());
		});
	}

	private static String blankToNull(String value, int max) {
		if (value == null || value.isBlank()) return null;
		if (value.strip().length() > max) throw invalidSearch();
		return value.strip();
	}

	private static String choice(String value, List<String> allowed, String fallback) {
		if (value == null || value.isBlank()) return fallback;
		String normalized = value.strip().toUpperCase(Locale.ROOT);
		if (!allowed.contains(normalized)) throw invalidSearch();
		return normalized;
	}

	private static String required(String value, int max) {
		if (value == null || value.isBlank() || value.strip().length() > max) throw invalidImport();
		return value.strip();
	}

	private static String optional(String value, int max) {
		if (value == null || value.isBlank()) return null;
		if (value.strip().length() > max) throw invalidImport();
		return value.strip();
	}

	private static String enumValue(String value, List<String> allowed) {
		String normalized = value == null ? "UNKNOWN" : value.strip().toUpperCase(Locale.ROOT);
		if (!allowed.contains(normalized)) throw invalidImport();
		return normalized;
	}

	private static boolean safePublicUrl(String value) {
		try {
			URI uri = URI.create(value.strip());
			String host = uri.getHost();
			if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) || host == null
					|| host.isBlank() || uri.getUserInfo() != null) return false;
			String normalized = host.toLowerCase(Locale.ROOT);
			if (normalized.equals("localhost") || normalized.endsWith(".local") || normalized.endsWith(".internal")) {
				return false;
			}
			if (normalized.matches("[0-9.]+") || normalized.contains(":")) {
				java.net.InetAddress address = java.net.InetAddress.getByName(normalized);
				return !address.isAnyLocalAddress() && !address.isLoopbackAddress() && !address.isLinkLocalAddress()
						&& !address.isSiteLocalAddress();
			}
			return true;
		}
		catch (Exception ignored) {
			return false;
		}
	}

	private static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND.value(), ErrorCodes.NOT_FOUND, "Job not found",
				"The requested job is unavailable.");
	}

	private static ApiException invalidSearch() {
		return new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid search",
				"Check the search filters and page size.");
	}

	private static ApiException invalidImport() {
		return new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid job details",
				"Enter a valid public job URL and review the required listing details.");
	}

	public record JobImportRequest(String url, String title, String company, String location, String employmentType,
			String workMode, String description) { }
}
