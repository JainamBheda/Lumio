package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;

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
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.jobs.api.CandidateJobsService.JobImportRequest;
import com.lumio.jobs.api.JobResponses;
import com.lumio.jobs.api.JobSourceOperationsService;
import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.infrastructure.IngestionRunService;
import com.lumio.jobs.infrastructure.JobSourceEntity;
import com.lumio.jobs.infrastructure.JobSourceRepository;

/** A configured board is fetched from a local stub and its listings reach candidates. */
@SpringBootTest(properties = {"lumio.jobs.initial-delay-ms=3600000", "lumio.jobs.retry-poll-ms=3600000"})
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

	private UUID sourceId;

	@BeforeEach
	void reset() {
		jdbc.execute("TRUNCATE ingestion_source_locks, ingestion_runs, job_source_references, jobs, job_sources, users CASCADE");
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
		assertThat(jobs.search(candidate(), null, null, null, null))
				.extracting(JobResponses.JobCard::title).containsExactly("Junior Analyst");
	}

	@Test
	void privateImportNeverAbsorbsAPublicListing() {
		String owner = candidate();
		String other = candidate();
		var imported = jobs.importJob(owner, new JobImportRequest(LISTING_URL, "Junior Analyst", "Example Labs",
				"Pune", "FULL_TIME", "ONSITE", "Analyse data."));

		runs.trigger(sourceId);

		assertThat(jobs.search(other, null, null, null, null)).singleElement()
				.satisfies(job -> assertThat(job.id()).isNotEqualTo(imported.id()));
		assertThat(jobs.search(owner, null, null, null, null)).hasSize(2);
	}

	@Test
	void unreadableResponseFailsTheRunAndClosesNothing() {
		runs.trigger(sourceId);
		PAYLOAD.set("{\"message\":\"maintenance\"}");

		var run = runs.get(runs.trigger(sourceId));

		assertThat(run.status()).isEqualTo("FAILED");
		assertThat(jobs.search(candidate(), null, null, null, null)).hasSize(1);
	}

	@Test
	void listingRemovedFromTheBoardIsClosed() {
		runs.trigger(sourceId);
		PAYLOAD.set(board());

		runs.trigger(sourceId);

		assertThat(jobs.search(candidate(), null, null, null, null)).isEmpty();
	}

	@Test
	void uncertainDuplicateWaitsForReviewAndCanBeApproved() {
		runs.trigger(sourceId);
		PAYLOAD.set(board(listing(1, "Junior Analyst", "Pune", LISTING_URL),
				listing(2, "Junior Analyst", "Mumbai", "https://careers.example/jobs/2")));
		runs.trigger(sourceId);
		String viewer = candidate();
		assertThat(jobs.search(viewer, null, null, null, null)).hasSize(1);

		var waiting = operations.needsReview();
		assertThat(waiting).singleElement().satisfies(item -> assertThat(item.location()).isEqualTo("Mumbai"));
		operations.approve(waiting.get(0).id());

		assertThat(jobs.search(viewer, null, null, null, null)).hasSize(2);
		assertThat(operations.needsReview()).isEmpty();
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
				exchange.getResponseHeaders().add("Content-Type", "application/json");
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
