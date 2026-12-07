package com.lumio.common.tasks;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Deduplication, retries, final failure and lease recovery of the background task queue. */
@SpringBootTest
@Testcontainers
class TaskQueueIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	static final List<String> ECHOED = new CopyOnWriteArrayList<>();
	static final AtomicInteger FLAKY_CALLS = new AtomicInteger();

	@TestConfiguration
	static class Handlers {

		@Bean
		TaskHandler echo() {
			return new TaskHandler() {
				@Override public String kind() { return "TEST_ECHO"; }
				@Override public void handle(Map<String, String> payload) { ECHOED.add(payload.get("value")); }
			};
		}

		/** Fails twice, then succeeds. */
		@Bean
		TaskHandler flaky() {
			return new TaskHandler() {
				@Override public String kind() { return "TEST_FLAKY"; }
				@Override public void handle(Map<String, String> payload) {
					if (FLAKY_CALLS.incrementAndGet() <= 2) throw new IllegalStateException("not yet");
				}
			};
		}

		@Bean
		TaskHandler broken() {
			return new TaskHandler() {
				@Override public String kind() { return "TEST_BROKEN"; }
				@Override public void handle(Map<String, String> payload) {
					throw new UnsupportedOperationException("candidate@example.com must never reach the table");
				}
			};
		}
	}

	@Autowired private TaskQueue queue;
	@Autowired private TaskWorker worker;
	@Autowired private JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		jdbc.update("DELETE FROM background_tasks");
		ECHOED.clear();
		FLAKY_CALLS.set(0);
	}

	@Test
	void aWaitingTaskIsNotQueuedTwice() {
		assertThat(queue.enqueue("TEST_ECHO", "k", Map.of("value", "first"))).isTrue();
		assertThat(queue.enqueue("TEST_ECHO", "k", Map.of("value", "second"))).isFalse();
		assertThat(queue.outstanding("TEST_ECHO")).isEqualTo(1);

		assertThat(worker.drain()).isEqualTo(1);

		assertThat(ECHOED).containsExactly("first");
		assertThat(queue.outstanding("TEST_ECHO")).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM background_tasks", Integer.class)).isZero();
	}

	@Test
	void aDelayedTaskWaitsForThePollButNotForDrain() {
		queue.enqueue("TEST_ECHO", "later", Map.of("value", "later"), Duration.ofHours(1), 5);

		worker.poll();
		assertThat(ECHOED).isEmpty();

		worker.drain();
		assertThat(ECHOED).containsExactly("later");
	}

	@Test
	void aFailedTaskIsRetriedWithBackoffUntilItSucceeds() {
		queue.enqueue("TEST_FLAKY", "f", Map.of());

		worker.poll();
		assertThat(FLAKY_CALLS).hasValue(1);
		var retry = jdbc.queryForMap("SELECT status, attempts, last_error, run_after > now() AS later FROM background_tasks");
		assertThat(retry).containsEntry("status", "PENDING").containsEntry("attempts", 1)
				.containsEntry("last_error", "IllegalStateException").containsEntry("later", true);

		worker.drain();

		assertThat(FLAKY_CALLS).hasValue(3);
		assertThat(queue.outstanding("TEST_FLAKY")).isZero();
	}

	@Test
	void aTaskOutOfAttemptsIsKeptAsFailedWithoutItsMessage() {
		queue.enqueue("TEST_BROKEN", "b", Map.of(), Duration.ZERO, 2);

		worker.drain();

		var failed = jdbc.queryForMap("SELECT status, attempts, last_error FROM background_tasks");
		assertThat(failed).containsEntry("status", "FAILED").containsEntry("attempts", 2)
				.containsEntry("last_error", "UnsupportedOperationException");
		// A failed task does not block new work with the same key.
		assertThat(queue.enqueue("TEST_BROKEN", "b", Map.of())).isTrue();
	}

	@Test
	void aRunWhoseLeaseLapsedIsRunAgain() {
		queue.enqueue("TEST_ECHO", "crashed", Map.of("value", "again"));
		jdbc.update("UPDATE background_tasks SET status = 'RUNNING', attempts = 1, locked_until = now() - interval '1 minute'");

		worker.poll();

		assertThat(ECHOED).containsExactly("again");
		assertThat(queue.outstanding("TEST_ECHO")).isZero();
	}

	@Test
	void tasksWithTheSameKeyNeverRunTogether() {
		queue.enqueue("TEST_ECHO", "busy", Map.of("value", "running"));
		jdbc.update("UPDATE background_tasks SET status = 'RUNNING', locked_until = now() + interval '5 minutes'");
		// New work for a running key is accepted and waits for the run to finish.
		assertThat(queue.enqueue("TEST_ECHO", "busy", Map.of("value", "next"))).isTrue();

		assertThat(worker.drain()).isZero();
		assertThat(ECHOED).isEmpty();

		jdbc.update("DELETE FROM background_tasks WHERE status = 'RUNNING'");
		worker.drain();
		assertThat(ECHOED).containsExactly("next");
	}

	@Test
	void aLapsedRunGivesWayToNewerWorkWithTheSameKey() {
		queue.enqueue("TEST_ECHO", "dup", Map.of("value", "old"));
		jdbc.update("UPDATE background_tasks SET status = 'RUNNING', locked_until = now() - interval '1 minute'");
		queue.enqueue("TEST_ECHO", "dup", Map.of("value", "new"));

		worker.drain();

		assertThat(ECHOED).containsExactly("new");
	}
}
