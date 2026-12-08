package com.lumio.admin;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.security.AdminAuthorizationService;
import com.lumio.jobs.api.BoardCrawlService;
import com.lumio.jobs.api.BoardDiscoveryService;
import com.lumio.jobs.api.IngestionOperations;
import com.lumio.jobs.api.JobSourceOperationsService;
import com.lumio.jobs.api.JobSourceOperationsService.AuditEntry;
import com.lumio.jobs.api.JobSourceOperationsService.ImportResult;
import com.lumio.jobs.api.JobSourceOperationsService.ReviewItem;
import com.lumio.jobs.api.JobSourceOperationsService.ReviewRequest;
import com.lumio.jobs.api.JobSourceOperationsService.SourceHealth;
import com.lumio.jobs.api.JobSourceOperationsService.SourceRequest;
import com.lumio.jobs.api.JobSupplyOverviewService;

/** Allowlist-only job source operations. */
@RestController
@RequestMapping("/api/v1/admin/job-sources")
public class JobSourceAdminController {

	private final AdminAuthorizationService authorization;
	private final JobSourceOperationsService operations;
	private final IngestionOperations runs;
	private final BoardDiscoveryService discovery;
	private final JobSupplyOverviewService overview;
	private final BoardCrawlService crawl;

	public JobSourceAdminController(AdminAuthorizationService authorization, JobSourceOperationsService operations,
			IngestionOperations runs, BoardDiscoveryService discovery, JobSupplyOverviewService overview,
			BoardCrawlService crawl) {
		this.crawl = crawl;
		this.discovery = discovery;
		this.overview = overview;
		this.authorization = authorization;
		this.operations = operations;
		this.runs = runs;
	}

	@GetMapping
	public List<SourceHealth> list(@AuthenticationPrincipal UserDetails user) {
		admin(user);
		return operations.list();
	}

	/** Job supply at a glance: visible listings, freshness, providers, source health, daily changes, failed syncs. */
	@GetMapping("/overview")
	public JobSupplyOverviewService.Overview overview(@AuthenticationPrincipal UserDetails user) {
		admin(user);
		return overview.overview();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public SourceHealth create(@AuthenticationPrincipal UserDetails user, @RequestBody SourceRequest request) {
		return operations.create(admin(user), request);
	}

	@PutMapping("/{id}")
	public SourceHealth update(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@RequestBody SourceRequest request) {
		return operations.update(admin(user), id, request);
	}

	/** Finds job boards a careers page links to, or its structured job data. Stores nothing. */
	@PostMapping("/discover")
	public BoardDiscoveryService.Discovery discover(@AuthenticationPrincipal UserDetails user,
			@RequestBody DiscoverRequest request) {
		admin(user);
		return discovery.discover(request.careersUrl());
	}

	public record DiscoverRequest(String careersUrl) { }

	/** Recent Common Crawl board searches, recently checked boards and the run limits. */
	@GetMapping("/board-search")
	public BoardCrawlService.Overview boardSearches(@AuthenticationPrincipal UserDetails user) {
		admin(user);
		return crawl.overview();
	}

	/** Starts a board search in the background; poll the overview for its outcome. */
	@PostMapping("/board-search")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public BoardCrawlService.Run startBoardSearch(@AuthenticationPrincipal UserDetails user,
			@RequestBody BoardCrawlService.StartRequest request) {
		return crawl.start(admin(user), request);
	}

	@PostMapping("/import-registry")
	public ImportResult importRegistry(@AuthenticationPrincipal UserDetails user) {
		return operations.importRegistry(admin(user));
	}

	@PostMapping("/{id}/review")
	public SourceHealth review(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id,
			@RequestBody ReviewRequest request) {
		return operations.review(admin(user), id, request);
	}

	@PostMapping("/{id}/verify")
	public SourceHealth verify(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		return operations.verify(admin(user), id);
	}

	@GetMapping("/{id}/audit")
	public List<AuditEntry> audit(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		admin(user);
		return operations.history(id);
	}

	@PostMapping("/{id}/disable")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void disable(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		operations.setEnabled(admin(user), id, false);
	}

	@PostMapping("/{id}/enable")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void enable(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		operations.setEnabled(admin(user), id, true);
	}

	/** Starts a sync in the background. The run comes back RUNNING; poll the source list or the run for its outcome. */
	@PostMapping("/{id}/sync")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public IngestionOperations.RunSummary sync(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		String actor = admin(user);
		var run = runs.get(runs.start(id));
		operations.record(actor, id, "SYNC_REQUESTED", "Run " + run.id() + " started");
		return run;
	}

	@PostMapping("/{id}/ingestion-runs")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public IngestionOperations.RunSummary trigger(@AuthenticationPrincipal UserDetails user, @PathVariable UUID id) {
		return sync(user, id);
	}

	@GetMapping("/ingestion-runs")
	public List<IngestionOperations.RunSummary> runs(@AuthenticationPrincipal UserDetails user,
			@RequestParam(required = false) UUID sourceId, @RequestParam(required = false) String status,
			@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
		admin(user);
		if (page < 0 || size < 1 || size > 100) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid pagination",
					"Use a page of zero or more and a size from 1 to 100.");
		}
		return runs.list(sourceId, status, from, to, page, size);
	}

	@GetMapping("/ingestion-runs/{runId}")
	public IngestionOperations.RunSummary run(@AuthenticationPrincipal UserDetails user, @PathVariable UUID runId) {
		admin(user);
		return runs.get(runId);
	}

	@PostMapping("/ingestion-runs/{runId}/retry")
	public IngestionOperations.RunSummary retry(@AuthenticationPrincipal UserDetails user, @PathVariable UUID runId) {
		String actor = admin(user);
		var run = runs.get(runs.retry(runId));
		operations.record(actor, run.sourceId(), "RETRY_REQUESTED", run.status());
		return run;
	}

	@GetMapping("/needs-review")
	public List<ReviewItem> needsReview(@AuthenticationPrincipal UserDetails user) {
		admin(user);
		return operations.needsReview();
	}

	@PostMapping("/needs-review/{jobId}/approve")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void approve(@AuthenticationPrincipal UserDetails user, @PathVariable UUID jobId) {
		admin(user);
		operations.approve(jobId);
	}

	/** Checks the allowlist and returns the operator's address for the audit trail. */
	private String admin(UserDetails user) {
		String email = user == null ? null : user.getUsername();
		authorization.requireAdmin(email);
		return email;
	}
}
