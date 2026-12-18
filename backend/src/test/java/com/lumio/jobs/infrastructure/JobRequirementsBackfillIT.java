package com.lumio.jobs.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.jobs.analysis.JobDescriptionAnalysisService;

import tools.jackson.databind.json.JsonMapper;

/** The startup backfill next to a job sync that writes the same listings. Runs without the application. */
@Testcontainers
class JobRequirementsBackfillIT {

	@Container
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	private static final UUID FIRST = UUID.fromString("00000000-0000-4000-8000-000000000001");
	private static final UUID SECOND = UUID.fromString("00000000-0000-4000-8000-000000000002");
	private static final UUID THIRD = UUID.fromString("00000000-0000-4000-8000-000000000003");

	private static JdbcTemplate jdbc;
	private static TransactionTemplate sync;
	private static JobRequirementsIndexer indexer;

	@BeforeAll
	static void migrate() {
		var database = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
		Flyway.configure().dataSource(database).locations("classpath:db/migration").load().migrate();
		jdbc = new JdbcTemplate(database);
		var transactions = new JdbcTransactionManager(database);
		sync = new TransactionTemplate(transactions);
		indexer = new JobRequirementsIndexer(new JobDescriptionAnalysisService(), jdbc, JsonMapper.builder().build(),
				transactions);
	}

	@BeforeEach
	void threeOutdatedListings() {
		jdbc.execute("TRUNCATE jobs, job_sources, companies CASCADE");
		UUID company = UUID.randomUUID();
		jdbc.update("INSERT INTO companies (id, name, normalized_name) VALUES (?, 'Acme', 'acme')", company);
		UUID source = UUID.randomUUID();
		jdbc.update("INSERT INTO job_sources (id, company_id, provider, board_id) VALUES (?, ?, 'GREENHOUSE', 'acme')",
				source, company);
		for (UUID id : new UUID[] {FIRST, SECOND, THIRD}) outdated(id, company, source);
	}

	@Test
	void aSyncWritingTheSameListingsInTheOppositeOrderDeadlocksWithNeither() {
		CompletableFuture<Void> backfill = sync.execute(status -> {
			touch(SECOND);
			var running = CompletableFuture.runAsync(indexer::backfill);
			awaitBlockedBackfill();
			// The backfill has finished the first listing and waits for the second. If it still held the first,
			// this update and the backfill would wait for each other.
			touch(FIRST);
			return running;
		});

		assertThatCode(() -> backfill.get(30, TimeUnit.SECONDS)).doesNotThrowAnyException();
		assertThat(outdatedCount()).isZero();
	}

	@Test
	void aListingTheSyncAnalysedMeanwhileKeepsTheSyncsResult() {
		CompletableFuture<Void> backfill = sync.execute(status -> {
			jdbc.update("UPDATE jobs SET title='Data Analyst' WHERE id=?", SECOND);
			indexer.index(SECOND, "Data Analyst", "Pune", "ONSITE", "FULL_TIME", "SQL required.");
			var running = CompletableFuture.runAsync(indexer::backfill);
			awaitBlockedBackfill();
			return running;
		});

		assertThatCode(() -> backfill.get(30, TimeUnit.SECONDS)).doesNotThrowAnyException();
		assertThat(jdbc.queryForObject("SELECT analysis_hash FROM jobs WHERE id=?", String.class, SECOND))
				.isEqualTo(JobRequirementsIndexer.inputHash("Data Analyst", "Pune", "ONSITE", "FULL_TIME", "SQL required."));
		assertThat(outdatedCount()).isZero();
	}

	@Test
	void aListingThatFailsIsLeftForLaterWithoutStoppingTheRestOrTheApplication() {
		jdbc.execute("ALTER TABLE jobs ADD CONSTRAINT refuse_second CHECK (id <> '" + SECOND
				+ "' OR requirements_version IS DISTINCT FROM '" + JobDescriptionAnalysisService.VERSION + "')");
		try {
			assertThatCode(indexer::backfill).doesNotThrowAnyException();
			assertThat(jdbc.queryForList("SELECT id FROM jobs WHERE requirements_version IS DISTINCT FROM ?", UUID.class,
					JobDescriptionAnalysisService.VERSION)).containsExactly(SECOND);
		}
		finally {
			jdbc.execute("ALTER TABLE jobs DROP CONSTRAINT refuse_second");
		}
		// The next start picks it up.
		indexer.backfill();
		assertThat(outdatedCount()).isZero();
	}

	private static void outdated(UUID id, UUID company, UUID source) {
		String url = "https://careers.example/jobs/" + id;
		jdbc.update("INSERT INTO jobs (id, company_id, source_id, external_id, title, location, work_mode, employment_type, "
				+ "description, apply_url, source_url, normalized_title, normalized_company, normalized_location, "
				+ "normalized_description, requirements_version) VALUES (?, ?, ?, ?, 'Java Developer', 'Pune', 'ONSITE', "
				+ "'FULL_TIME', 'Java and SQL required.', ?, ?, 'java developer', 'acme', 'pune', 'java and sql required.', "
				+ "'an-older-version')", id, company, source, id.toString(), url, url);
	}

	/** What a sync does to a listing it has seen again. */
	private static void touch(UUID id) {
		jdbc.update("UPDATE jobs SET last_verified_at=now() WHERE id=?", id);
	}

	private static int outdatedCount() {
		return jdbc.queryForObject("SELECT count(*) FROM jobs WHERE requirements_version IS DISTINCT FROM ? OR analysis IS NULL",
				Integer.class, JobDescriptionAnalysisService.VERSION);
	}

	/** Waits until the backfill is waiting for a lock the sync holds. */
	private static void awaitBlockedBackfill() {
		Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
		while (jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class) == 0) {
			if (Instant.now().isAfter(deadline)) throw new AssertionError("The backfill never reached the locked listing");
			try { Thread.sleep(20); }
			catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new AssertionError(exception);
			}
		}
	}
}
