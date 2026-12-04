package com.lumio.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.infrastructure.IngestionRunService;
import com.lumio.jobs.infrastructure.JobIngestionService;
import com.lumio.jobs.infrastructure.JobSourceEntity;
import com.lumio.jobs.infrastructure.JobSourceRepository;

/** Run history, locking and retry behaviour against a real database. Provider fetches are mocked. */
@SpringBootTest(properties = {"lumio.jobs.initial-delay-ms=3600000", "lumio.jobs.retry-poll-ms=3600000"})
@Testcontainers
class IngestionRunServiceIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private IngestionRunService runs;
	@Autowired private JobSourceRepository sources;
	@Autowired private CompanyDirectoryService companies;
	@Autowired private JdbcTemplate jdbc;
	@MockitoBean private JobIngestionService ingestion;

	private UUID sourceId;

	@BeforeEach
	void createSource() {
		jdbc.update("DELETE FROM ingestion_source_locks");
		jdbc.update("DELETE FROM ingestion_runs");
		jdbc.update("DELETE FROM job_sources");
		var company = companies.getOrCreate("Example Labs");
		sourceId = sources.save(new JobSourceEntity(UUID.randomUUID(), company.id(), JobSourceType.GREENHOUSE,
				"example-" + UUID.randomUUID(), true)).id();
	}

	@Test
	void manualTriggerRecordsACompletedRun() {
		when(ingestion.syncSource(sourceId)).thenReturn(result(null));

		var run = runs.get(runs.trigger(sourceId));

		assertThat(run.status()).isEqualTo("COMPLETED");
		assertThat(run.created()).isEqualTo(2);
		assertThat(runs.list(null, null, null, null, 0, 10)).hasSize(1);
		assertThat(runs.list(sourceId, "COMPLETED", Instant.EPOCH, Instant.now().plusSeconds(60), 0, 10)).hasSize(1);
	}

	@Test
	void scheduledPollRunsADueSourceOnce() {
		when(ingestion.syncSource(sourceId)).thenReturn(result(null));

		runs.scheduleDueSources();

		assertThat(runs.list(sourceId, null, null, null, 0, 10)).singleElement()
				.satisfies(run -> assertThat(run.triggerType()).isEqualTo("SCHEDULED"));
	}

	@Test
	void transientFailureIsScheduledForRetryAndRetried() {
		when(ingestion.syncSource(sourceId)).thenReturn(result("HTTP_503"), result(null));
		UUID failed = runs.trigger(sourceId);
		assertThat(runs.get(failed).status()).isEqualTo("FAILED");

		jdbc.update("UPDATE ingestion_runs SET next_retry_at = ? WHERE id = ?",
				Timestamp.from(Instant.now().minusSeconds(5)), failed);
		runs.retryDueRuns();

		assertThat(runs.list(sourceId, "COMPLETED", null, null, 0, 10)).singleElement()
				.satisfies(run -> assertThat(run.retryCount()).isEqualTo(1));
	}

	@Test
	void unexpectedSyncExceptionLeavesAFailedRunAndReleasesTheLock() {
		when(ingestion.syncSource(sourceId)).thenThrow(new IllegalStateException("boom"));

		runs.trigger(sourceId);

		assertThat(runs.list(sourceId, null, null, null, 0, 10)).singleElement()
				.satisfies(run -> assertThat(run.status()).isEqualTo("FAILED"));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ingestion_source_locks", Integer.class)).isZero();
	}

	@Test
	void activeLockPreventsAnOverlappingRun() {
		when(ingestion.syncSource(sourceId)).thenReturn(result(null));
		UUID first = runs.trigger(sourceId);
		jdbc.update("INSERT INTO ingestion_source_locks(source_id, run_id, locked_until) VALUES (?, ?, ?)",
				sourceId, first, Timestamp.from(Instant.now().plusSeconds(600)));

		assertThatThrownBy(() -> runs.trigger(sourceId)).isInstanceOf(RuntimeException.class);

		assertThat(runs.list(sourceId, "CANCELLED", null, null, 0, 10)).hasSize(1);
	}

	private static JobIngestionService.SyncResult result(String error) {
		return error == null
				? new JobIngestionService.SyncResult(2, 2, 2, 0, 0, 0, 0, 0, false, null)
				: new JobIngestionService.SyncResult(0, 0, 0, 0, 0, 1, 0, 0, true, error);
	}
}
