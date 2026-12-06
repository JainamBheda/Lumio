package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.sun.net.httpserver.HttpServer;

import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.jobs.api.JobResponses;
import com.lumio.jobs.api.JobSourceOperationsService;
import com.lumio.jobs.api.JobSourceOperationsService.ReviewRequest;
import com.lumio.jobs.api.JobSourceOperationsService.SourceHealth;
import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.infrastructure.IngestionRunService;
import com.lumio.jobs.infrastructure.JobSourceEntity;
import com.lumio.jobs.infrastructure.JobSourceRepository;
import com.lumio.jobs.infrastructure.JobSourceStartup;

/**
 * Listings reach candidates with nobody opening Admin: the startup step approves sources of operator-approved
 * providers, and the scheduler's first poll syncs them. A failing source does not stop the others.
 */
@SpringBootTest(properties = {"lumio.jobs.approved-providers=greenhouse", "lumio.jobs.min-request-interval-ms=0",
		"lumio.jobs.retry-backoff-ms=0", "lumio.jobs.allow-private-hosts=true"})
@Testcontainers
class AutomaticJobDiscoveryIT {

	private static final HttpServer BOARDS = startBoards();

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@DynamicPropertySource
	static void stubProvider(DynamicPropertyRegistry registry) {
		registry.add("lumio.jobs.greenhouse-url", () -> "http://127.0.0.1:" + BOARDS.getAddress().getPort());
		registry.add("lumio.jobs.lever-url", () -> "http://127.0.0.1:" + BOARDS.getAddress().getPort());
	}

	@AfterAll
	static void stopBoards() {
		BOARDS.stop(0);
	}

	@Autowired private JobSourceStartup startup;
	@Autowired private IngestionRunService runs;
	@Autowired private JobSourceOperationsService operations;
	@Autowired private JobSourceRepository sources;
	@Autowired private CompanyDirectoryService companies;
	@Autowired private CandidateJobsService jobs;
	@Autowired private UserAccountRepository users;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private PlatformTransactionManager transactionManager;

	@BeforeEach
	void reset() {
		jdbc.execute("TRUNCATE ingestion_source_locks, ingestion_runs, job_source_references, jobs, job_source_audit, "
				+ "job_sources, users, companies CASCADE");
	}

	@Test
	void approvedProviderListingsReachCandidatesWithoutAnyAdminAction() {
		UUID healthy = pending(JobSourceType.GREENHOUSE, "healthy", "Healthy Labs");
		UUID broken = pending(JobSourceType.GREENHOUSE, "broken", "Broken Labs");
		UUID notApproved = pending(JobSourceType.LEVER, "lever-board", "Lever Labs");
		UUID heldBack = pending(JobSourceType.GREENHOUSE, "held-back", "Held Back Labs");
		// A person put this one back to pending in Admin; the provider setting must not overrule them.
		operations.review("founder@example.com", heldBack, new ReviewRequest("PENDING", null, null));

		startup.prepare();
		runs.scheduleDueSources();

		assertThat(jobs.search(candidate(), CandidateJobsService.SearchRequest.firstPage()).items())
				.extracting(JobResponses.JobCard::title).containsExactly("Graduate Data Analyst");

		SourceHealth ok = health(healthy);
		assertThat(ok.policyStatus()).isEqualTo("APPROVED");
		assertThat(ok.lastSuccessfulRunAt()).isNotNull();
		assertThat(ok.lastSyncedAt()).isNotNull();
		assertThat(ok.lastRun().status()).isEqualTo("COMPLETED");
		assertThat(ok.activeJobs()).isEqualTo(1);
		assertThat(ok.lastError()).isNull();
		assertThat(jdbc.queryForObject("SELECT actor FROM job_source_audit WHERE source_id=? AND action='REVIEW_APPROVED'",
				String.class, healthy)).isEqualTo(JobSourceOperationsService.PROVIDER_SETTING_ACTOR);
		assertThat(jdbc.queryForObject("SELECT trigger_type FROM ingestion_runs WHERE source_id=?", String.class, healthy))
				.isEqualTo("SCHEDULED");

		// The failure is recorded honestly: no success time, the provider's error, and a retry scheduled.
		SourceHealth failed = health(broken);
		assertThat(failed.lastRun().status()).isEqualTo("FAILED");
		assertThat(failed.lastRun().errorSummary()).isEqualTo("HTTP_500");
		assertThat(failed.lastSuccessfulRunAt()).isNull();
		assertThat(failed.lastError()).isEqualTo("HTTP_500");
		assertThat(jdbc.queryForObject("SELECT next_retry_at IS NOT NULL FROM ingestion_runs WHERE source_id=?",
				Boolean.class, broken)).isTrue();

		for (UUID untouched : new UUID[] {notApproved, heldBack}) {
			assertThat(health(untouched).policyStatus()).isEqualTo("PENDING");
			assertThat(jdbc.queryForObject("SELECT count(*) FROM ingestion_runs WHERE source_id=?", Integer.class, untouched))
					.isZero();
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ingestion_source_locks", Integer.class)).isZero();

		// A second poll inside the sync interval fetches nothing new.
		runs.scheduleDueSources();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ingestion_runs WHERE source_id=?", Integer.class, healthy))
				.isEqualTo(1);
	}

	@Test
	void aSourceAddedInAdminForAnApprovedProviderIsApprovedAndSyncedOnTheNextPoll() {
		var added = operations.create("founder@example.com", new JobSourceOperationsService.SourceRequest("Healthy Labs",
				"GREENHOUSE", "healthy", null, null, null, true, null, null));

		assertThat(added.policyStatus()).isEqualTo("APPROVED");
		runs.scheduleDueSources();
		assertThat(health(added.id()).lastSuccessfulRunAt()).isNotNull();
	}

	@Test
	void aRunLeftRunningByAStoppedProcessIsRecordedAsFailed() {
		UUID source = pending(JobSourceType.GREENHOUSE, "healthy", "Healthy Labs");
		startup.prepare();
		UUID orphan = UUID.randomUUID();
		jdbc.update("INSERT INTO ingestion_runs(id,source_id,source_name,trigger_type,status,started_at,retry_count,max_retries,"
				+ "created_at,updated_at) VALUES (?,?,'Healthy Labs','SCHEDULED','RUNNING',now()-interval '10 minutes',0,3,"
				+ "now()-interval '10 minutes',now()-interval '10 minutes')", orphan, source);
		jdbc.update("INSERT INTO ingestion_source_locks(source_id,run_id,locked_until) VALUES (?,?,now()-interval '1 minute')",
				source, orphan);

		runs.scheduleDueSources();

		assertThat(runs.get(orphan).status()).isEqualTo("FAILED");
		assertThat(runs.get(orphan).errorSummary()).contains("interruption");
	}

	/** Two feeds syncing at once can name the same new employer; both must get the same company, neither fails. */
	@Test
	void concurrentSyncsNamingTheSameEmployerShareOneCompany() throws Exception {
		var transactions = new TransactionTemplate(transactionManager);
		var bothInside = new CyclicBarrier(2);
		Callable<UUID> create = () -> transactions.execute(status -> {
			try {
				bothInside.await(10, TimeUnit.SECONDS);
			}
			catch (Exception exception) {
				throw new IllegalStateException(exception);
			}
			UUID id = companies.getOrCreate("Brand New Employer").id();
			// Hold the transaction open so the other one has to wait on the same name.
			try {
				Thread.sleep(300);
			}
			catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
			}
			return id;
		});
		var pool = Executors.newFixedThreadPool(2);
		try {
			Future<UUID> first = pool.submit(create);
			Future<UUID> second = pool.submit(create);
			assertThat(first.get(30, TimeUnit.SECONDS)).isEqualTo(second.get(30, TimeUnit.SECONDS));
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM companies WHERE normalized_name='brand new employer'",
				Integer.class)).isEqualTo(1);
	}

	private UUID pending(JobSourceType provider, String board, String company) {
		var owner = companies.getOrCreate(company);
		return sources.save(new JobSourceEntity(UUID.randomUUID(), owner.id(), provider, board, false)).id();
	}

	private SourceHealth health(UUID id) {
		return operations.list().stream().filter(source -> source.id().equals(id)).findFirst().orElseThrow();
	}

	private String candidate() {
		String email = "candidate-" + UUID.randomUUID() + "@example.com";
		users.save(new UserAccountEntity(UUID.randomUUID(), email, null, Instant.now()));
		return email;
	}

	/** Greenhouse-shaped boards: "healthy" lists one job, every other board answers HTTP 500. */
	private static HttpServer startBoards() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/", exchange -> {
				boolean healthy = exchange.getRequestURI().getPath().contains("/boards/healthy/");
				byte[] body = (healthy ? """
						{"jobs":[{"id":1,"title":"Graduate Data Analyst","location":{"name":"Bengaluru"},
						 "absolute_url":"https://careers.example/jobs/1","content":"&lt;p&gt;Analyse data.&lt;/p&gt;",
						 "updated_at":"2026-11-01T10:00:00Z"}]}
						""" : "{\"error\":\"unavailable\"}").getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(healthy ? 200 : 500, body.length);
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
