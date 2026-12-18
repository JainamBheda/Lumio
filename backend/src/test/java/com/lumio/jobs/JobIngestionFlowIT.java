package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.sun.net.httpserver.HttpServer;

import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.common.error.ApiException;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.jobs.api.CandidateJobsService.JobImportRequest;
import com.lumio.jobs.api.JobResponses;
import com.lumio.jobs.api.JobSourceOperationsService;
import com.lumio.jobs.api.JobSupplyOverviewService;
import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.infrastructure.IngestionRunService;
import com.lumio.jobs.infrastructure.JobSourceEntity;
import com.lumio.jobs.infrastructure.JobSourceRepository;

/** A configured board is fetched from a local stub and its listings reach candidates. */
@SpringBootTest(properties = {"lumio.jobs.initial-delay-ms=3600000", "lumio.jobs.retry-poll-ms=3600000",
		"lumio.jobs.min-request-interval-ms=0", "lumio.jobs.retry-backoff-ms=0", "lumio.jobs.allow-private-hosts=true"})
@Testcontainers
class JobIngestionFlowIT {

	private static final String LISTING_URL = "https://careers.example/jobs/1";
	private static final AtomicReference<String> PAYLOAD = new AtomicReference<>();
	private static final HttpServer BOARD = startBoard();

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@DynamicPropertySource
	static void stubProvider(DynamicPropertyRegistry registry) {
		registry.add("lumio.jobs.greenhouse-url", () -> "http://127.0.0.1:" + BOARD.getAddress().getPort());
		registry.add("lumio.jobs.remoteok-url", () -> "http://127.0.0.1:" + BOARD.getAddress().getPort());
	}

	@AfterAll
	static void stopBoard() {
		BOARD.stop(0);
	}

	@Autowired private IngestionRunService runs;
	@Autowired private JobSourceRepository sources;
	@Autowired private CompanyDirectoryService companies;
	@Autowired private CandidateJobsService jobs;
	@Autowired private JobSourceOperationsService operations;
	@Autowired private UserAccountRepository users;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private JobSupplyOverviewService supply;

	private UUID sourceId;

	@BeforeEach
	void reset() {
		jdbc.execute("TRUNCATE ingestion_source_locks, ingestion_runs, job_source_references, jobs, job_sources, users, companies CASCADE");
		var company = companies.getOrCreate("Example Labs");
		sourceId = sources.save(new JobSourceEntity(UUID.randomUUID(), company.id(), JobSourceType.GREENHOUSE,
				"example", true)).id();
		PAYLOAD.set(board(listing(1, "Junior Analyst", "Pune", LISTING_URL)));
	}

	@Test
	void syncedListingsReachCandidates() {
		var run = runs.get(runs.trigger(sourceId));

		assertThat(run.status()).isEqualTo("COMPLETED");
		assertThat(run.created()).isEqualTo(1);
		assertThat(jobs.search(candidate(), CandidateJobsService.SearchRequest.firstPage()).items())
				.extracting(JobResponses.JobCard::title).containsExactly("Junior Analyst");
	}

	@Test
	void privateImportNeverAbsorbsAPublicListing() {
		String owner = candidate();
		String other = candidate();
		var imported = jobs.importJob(owner, new JobImportRequest(LISTING_URL, "Junior Analyst", "Example Labs",
				"Pune", "FULL_TIME", "ONSITE", "Analyse data."));

		runs.trigger(sourceId);

		assertThat(jobs.search(other, CandidateJobsService.SearchRequest.firstPage()).items()).singleElement()
				.satisfies(job -> assertThat(job.id()).isNotEqualTo(imported.id()));
		assertThat(jobs.search(owner, CandidateJobsService.SearchRequest.firstPage()).items()).hasSize(2);
	}

	@Test
	void unreadableResponseFailsTheRunAndClosesNothing() {
		runs.trigger(sourceId);
		PAYLOAD.set("{\"message\":\"maintenance\"}");

		var run = runs.get(runs.trigger(sourceId));

		assertThat(run.status()).isEqualTo("FAILED");
		assertThat(jobs.search(candidate(), CandidateJobsService.SearchRequest.firstPage()).items()).hasSize(1);
	}

	@Test
	void listingRemovedFromTheBoardIsClosed() {
		runs.trigger(sourceId);
		PAYLOAD.set(board());

		runs.trigger(sourceId);

		assertThat(jobs.search(candidate(), CandidateJobsService.SearchRequest.firstPage()).items()).isEmpty();
	}

	@Test
	void uncertainDuplicateFromAnotherBoardWaitsForReviewAndCanBeApproved() {
		runs.trigger(sourceId);
		var company = companies.getOrCreate("Example Labs");
		UUID second = sources.save(new JobSourceEntity(UUID.randomUUID(), company.id(), JobSourceType.GREENHOUSE,
				"example-campus", true)).id();
		PAYLOAD.set(board(listing(2, "Junior Analyst", "Mumbai", "https://careers.example/jobs/2")));
		runs.trigger(second);
		String viewer = candidate();
		assertThat(jobs.search(viewer, CandidateJobsService.SearchRequest.firstPage()).items()).hasSize(1);

		var waiting = operations.needsReview();
		assertThat(waiting).singleElement().satisfies(item -> assertThat(item.location()).isEqualTo("Mumbai"));
		operations.approve(waiting.get(0).id());

		assertThat(jobs.search(viewer, CandidateJobsService.SearchRequest.firstPage()).items()).hasSize(2);
		assertThat(operations.needsReview()).isEmpty();
	}

	@Test
	void oneBoardPostingTheSameRoleInTwoCitiesShowsBoth() {
		PAYLOAD.set(board(listing(1, "Junior Analyst", "Pune", LISTING_URL),
				listing(2, "Junior Analyst", "Mumbai", "https://careers.example/jobs/2")));

		runs.trigger(sourceId);

		assertThat(jobs.search(candidate(), CandidateJobsService.SearchRequest.firstPage()).items()).hasSize(2);
		assertThat(operations.needsReview()).isEmpty();
	}

	@Test
	void repeatedPostingsAndRepeatedSyncsDoNotDuplicate() {
		PAYLOAD.set(board(listing(1, "Junior Analyst", "Pune", LISTING_URL), listing(1, "Junior Analyst", "Pune", LISTING_URL),
				listing(9, "Junior Analyst", "Pune", LISTING_URL)));

		runs.trigger(sourceId);
		runs.trigger(sourceId);

		assertThat(jdbc.queryForObject("SELECT count(*) FROM jobs", Integer.class)).isEqualTo(1);
	}

	@Test
	void indiaOnlySourcesSkipListingsElsewhereAndCountClosures() {
		jdbc.update("UPDATE job_sources SET india_only = true WHERE id = ?", sourceId);
		PAYLOAD.set(board(listing(1, "Junior Analyst", "Pune", LISTING_URL),
				listing(2, "Account Executive", "Boston", "https://careers.example/jobs/2")));
		var first = runs.get(runs.trigger(sourceId));
		PAYLOAD.set(board());

		var second = runs.get(runs.trigger(sourceId));

		assertThat(first.discovered()).isEqualTo(2);
		assertThat(first.created()).isEqualTo(1);
		assertThat(first.skipped()).isEqualTo(1);
		assertThat(second.closed()).isEqualTo(1);
		assertThat(jdbc.queryForList("SELECT status FROM job_status_history ORDER BY id", String.class))
				.containsExactly("ACTIVE", "CLOSED");
		assertThat(jdbc.queryForList("SELECT skill FROM job_skills", String.class)).isEmpty();
	}

	@Test
	void requirementsAreStoredForEachListing() {
		PAYLOAD.set(board(listing(1, "Junior Analyst", "Pune", LISTING_URL).replace("Analyse data.", "SQL required.")));

		runs.trigger(sourceId);

		assertThat(jdbc.queryForList("SELECT skill || ':' || importance FROM job_skills", String.class))
				.containsExactly("SQL:REQUIRED");
	}

	@Test
	void unreviewedSourcesAreNeverIngestedUntilApprovedWithANote() {
		String admin = "operator@example.com";
		var created = operations.create(admin, new JobSourceOperationsService.SourceRequest("Pending Labs", "GREENHOUSE",
				"pending-labs", "https://careers.example", "https://example.com", "Software", false, null, null));
		assertThat(created.policyStatus()).isEqualTo("PENDING");
		assertThatThrownBy(() -> runs.trigger(created.id())).isInstanceOf(ApiException.class);

		assertThat(operations.verify(admin, created.id())).satisfies(health -> {
			assertThat(health.verificationStatus()).isEqualTo("VERIFIED");
			assertThat(health.lastVerifiedCount()).isEqualTo(1);
		});
		assertThat(jdbc.queryForObject("SELECT count(*) FROM jobs", Integer.class)).isZero();
		assertThatThrownBy(() -> operations.review(admin, created.id(),
				new JobSourceOperationsService.ReviewRequest("APPROVED", "ok", null))).isInstanceOf(ApiException.class);

		operations.review(admin, created.id(), new JobSourceOperationsService.ReviewRequest("APPROVED",
				"Reviewed the careers page terms on the review date.", "title, location, description"));
		runs.trigger(created.id());

		assertThat(operations.list()).filteredOn(source -> source.id().equals(created.id())).singleElement()
				.satisfies(source -> {
					assertThat(source.activeJobs()).isEqualTo(1);
					assertThat(source.lastRun().created()).isEqualTo(1);
					assertThat(source.lastSuccessfulRunAt()).isNotNull();
					assertThat(source.industry()).isEqualTo("Software");
				});
		assertThat(operations.history(created.id())).extracting(JobSourceOperationsService.AuditEntry::action)
				.contains("CREATED", "VERIFIED", "REVIEW_APPROVED");
	}

	@Test
	void registryImportAddsOnlyVerifiedBoardsAwaitingReview() throws Exception {
		var boards = new java.util.ArrayList<String>();
		int unverified = 0;
		for (var entry : new tools.jackson.databind.json.JsonMapper()
				.readTree(getClass().getResourceAsStream("/job-source-registry.json").readAllBytes()).path("sources")) {
			if ("VERIFIED".equals(entry.path("status").asString(""))) {
				boards.add((entry.path("platform").asString("") + ":" + entry.path("boardId").asString("")).toLowerCase());
				assertThat(entry.path("company").asString("")).isNotBlank();
			}
			else unverified++;
		}
		assertThat(boards).isNotEmpty().doesNotHaveDuplicates();

		var result = operations.importRegistry("operator@example.com");

		assertThat(result.added()).isEqualTo(boards.size());
		assertThat(result.skipped()).isEqualTo(unverified);
		assertThat(operations.list()).filteredOn(source -> !source.id().equals(sourceId))
				.allSatisfy(source -> {
					assertThat(source.policyStatus()).isEqualTo("PENDING");
					assertThat(source.termsReviewed()).isFalse();
					assertThat(source.indiaOnly()).isTrue();
				});
		assertThat(operations.importRegistry("operator@example.com").added()).isZero();
	}

	@Test
	void feedListingsAreCreditedToTheirEmployerAndKeptOnlyWhenOpenToIndia() {
		var feed = companies.getOrCreate("Remote OK");
		UUID feedId = sources.save(new JobSourceEntity(UUID.randomUUID(), feed.id(), JobSourceType.REMOTE_OK, "all", true)).id();
		jdbc.update("UPDATE job_sources SET india_only = true WHERE id = ?", feedId);
		PAYLOAD.set("""
				[{"legal":"Link back to Remote OK."},
				 {"id":"11","position":"Backend Engineer","company":"Alpha Labs","location":"Worldwide",
				  "url":"https://remoteok.com/remote-jobs/11","apply_url":"https://remoteok.com/remote-jobs/11",
				  "description":"<p>Build Java services.</p>","date":"2026-12-04T10:00:00+00:00","tags":["java"]},
				 {"id":"12","position":"Support Lead","company":"Beta Inc","location":"US Only",
				  "url":"https://remoteok.com/remote-jobs/12","description":"<p>Help customers.</p>"},
				 {"id":"13","position":"Data Intern","company":"","location":"Asia",
				  "url":"https://remoteok.com/remote-jobs/13","description":"<p>No employer named.</p>"}]""");

		var run = runs.get(runs.trigger(feedId));

		assertThat(run.status()).isEqualTo("COMPLETED");
		assertThat(run.created()).isEqualTo(1);
		assertThat(run.skipped()).isEqualTo(2);
		assertThat(jobs.search(candidate(), CandidateJobsService.SearchRequest.firstPage()).items())
				.singleElement().satisfies(job -> {
					assertThat(job.company()).isEqualTo("Alpha Labs");
					assertThat(job.source()).isEqualTo("REMOTE_OK");
					assertThat(job.sourceUrl()).isEqualTo("https://remoteok.com/remote-jobs/11");
					assertThat(job.workMode()).isEqualTo("REMOTE");
				});
	}

	@Test
	void careersPageSourceKeepsTheEmployersStructuredPostingsAndNeedsAPageAddress() {
		String page = "http://127.0.0.1:" + BOARD.getAddress().getPort() + "/careers";
		assertThatThrownBy(() -> operations.create("operator@example.com", new JobSourceOperationsService.SourceRequest(
				"Acme", "CAREERS_PAGE", "acme", null, null, null, true, null, null))).isInstanceOf(ApiException.class);
		var created = operations.create("operator@example.com", new JobSourceOperationsService.SourceRequest(
				"Acme", "CAREERS_PAGE", page, null, null, null, true, null, null));
		jdbc.update("UPDATE job_sources SET policy_status='APPROVED', terms_reviewed=true WHERE id=?", created.id());
		PAYLOAD.set("""
				<html><script type="application/ld+json">[
				 {"@type":"JobPosting","title":"Graduate Engineer","identifier":"G-1","description":"Java.",
				  "validThrough":"2099-01-31T00:00:00Z",
				  "jobLocation":{"address":{"addressLocality":"Pune","addressCountry":"IN"}}},
				 {"@type":"JobPosting","title":"Sales Lead","identifier":"S-1",
				  "jobLocation":{"address":{"addressLocality":"Austin","addressCountry":"US"}}}]</script></html>""");

		var run = runs.get(runs.trigger(created.id()));

		assertThat(run.status()).isEqualTo("COMPLETED");
		assertThat(run.created()).isEqualTo(1);
		assertThat(jobs.search(candidate(), CandidateJobsService.SearchRequest.firstPage()).items())
				.filteredOn(job -> job.source().equals("CAREERS_PAGE")).singleElement().satisfies(job -> {
					assertThat(job.title()).isEqualTo("Graduate Engineer");
					assertThat(job.company()).isEqualTo("Acme");
					assertThat(job.location()).isEqualTo("Pune, India");
				});
		assertThat(jdbc.queryForObject("SELECT expires_at FROM jobs WHERE external_id='id:G-1'", java.sql.Timestamp.class))
				.isEqualTo(java.sql.Timestamp.from(Instant.parse("2099-01-31T00:00:00Z")));
	}

	@Test
	void listingsPastTheirClosingDateLeaveSearchAndAreClosed() {
		runs.trigger(sourceId);
		jdbc.update("UPDATE jobs SET expires_at = now() - interval '1 minute'");

		assertThat(jobs.search(candidate(), CandidateJobsService.SearchRequest.firstPage()).items()).isEmpty();
		assertThat(runs.closeExpired()).isEqualTo(1);
		assertThat(jdbc.queryForList("SELECT status FROM job_status_history ORDER BY id", String.class))
				.containsExactly("ACTIVE", "CLOSED");
		assertThat(runs.closeExpired()).isZero();
	}

	@Test
	void failuresInARowDegradeASourceAndPostponeItsNextSyncUntilASuccess() {
		PAYLOAD.set("{\"message\":\"maintenance\"}");
		runs.trigger(sourceId);
		runs.trigger(sourceId);

		var failing = operations.list().stream().filter(source -> source.id().equals(sourceId)).findFirst().orElseThrow();
		assertThat(failing.health()).isEqualTo("DEGRADED");
		assertThat(failing.consecutiveFailures()).isEqualTo(2);
		// A Greenhouse board's two hours doubled twice.
		assertThat(failing.nextSyncAt()).isBetween(Instant.now().plusSeconds(7 * 3600), Instant.now().plusSeconds(8 * 3600));

		PAYLOAD.set(board(listing(1, "Junior Analyst", "Pune", LISTING_URL)));
		runs.trigger(sourceId);

		var recovered = operations.list().stream().filter(source -> source.id().equals(sourceId)).findFirst().orElseThrow();
		assertThat(recovered.health()).isEqualTo("HEALTHY");
		assertThat(recovered.consecutiveFailures()).isZero();
		assertThat(recovered.jobsAddedLast7Days()).isEqualTo(1);
	}

	@Test
	void theDashboardOverviewCountsWhatCandidatesSeeAndWhatFailed() {
		runs.trigger(sourceId);
		PAYLOAD.set(board(listing(1, "Junior Analyst", "Pune", LISTING_URL),
				listing(2, "Data Intern", "Mumbai", "https://careers.example/jobs/2")));
		runs.trigger(sourceId);
		jdbc.update("UPDATE jobs SET expires_at = now() + interval '2 days' WHERE title='Data Intern'");
		jdbc.update("UPDATE jobs SET last_verified_at = now() - interval '10 days' WHERE title='Junior Analyst'");
		jobs.importJob(candidate(), new JobImportRequest("https://elsewhere.example/1", "Private Role", "Other Co",
				"Pune", "FULL_TIME", "ONSITE", "Private."));
		PAYLOAD.set("{\"message\":\"maintenance\"}");
		runs.trigger(sourceId);

		var overview = supply.overview();

		assertThat(overview.listings().visible()).isEqualTo(2);
		assertThat(overview.listings().addedLast7Days()).isEqualTo(2);
		assertThat(overview.listings().expiringNext7Days()).isEqualTo(1);
		assertThat(overview.freshness()).isEqualTo(new JobSupplyOverviewService.Freshness(1, 0, 1));
		assertThat(overview.providers()).singleElement()
				.isEqualTo(new JobSupplyOverviewService.ProviderCount("GREENHOUSE", 1, 2));
		assertThat(overview.sourceHealth()).containsEntry("DEGRADED", 1).containsEntry("HEALTHY", 0);
		assertThat(overview.days()).hasSize(14);
		var today = overview.days().getLast();
		assertThat(today.added()).isEqualTo(2);
		assertThat(today.runsSucceeded()).isEqualTo(2);
		assertThat(today.runsFailed()).isEqualTo(1);
		assertThat(overview.recentFailures()).singleElement().satisfies(failure -> {
			assertThat(failure.sourceId()).isEqualTo(sourceId);
			assertThat(failure.errorSummary()).isNotBlank();
		});

		PAYLOAD.set(board(listing(1, "Junior Analyst", "Pune", LISTING_URL)));
		runs.trigger(sourceId);
		assertThat(supply.overview().listings().closedLast7Days()).isEqualTo(1);
		assertThat(supply.overview().days().getLast().closed()).isEqualTo(1);
	}

	private String candidate() {
		String email = "candidate-" + UUID.randomUUID() + "@example.com";
		users.save(new UserAccountEntity(UUID.randomUUID(), email, null, Instant.now()));
		return email;
	}

	private static String listing(int id, String title, String location, String url) {
		return """
				{"id":%d,"title":"%s","location":{"name":"%s"},"absolute_url":"%s",
				 "content":"&lt;p&gt;Analyse data.&lt;/p&gt;","updated_at":"2026-11-01T10:00:00Z"}
				""".formatted(id, title, location, url);
	}

	private static String board(String... listings) {
		return "{\"jobs\":[" + String.join(",", listings) + "]}";
	}

	private static HttpServer startBoard() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/", exchange -> {
				byte[] body = PAYLOAD.get().getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", PAYLOAD.get().startsWith("<") ? "text/html" : "application/json");
				exchange.sendResponseHeaders(200, body.length);
				try (var out = exchange.getResponseBody()) {
					out.write(body);
				}
			});
			server.start();
			return server;
		}
		catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}
}
