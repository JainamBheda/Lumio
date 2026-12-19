package com.lumio.common.tasks;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Tasks queued here start without waiting for the poll, which doesn't come round again during the test, and tasks
 * someone is waiting for start even when every ordinary worker is busy.
 */
@SpringBootTest(properties = {"lumio.tasks.workers=1", "lumio.tasks.poll-ms=3600000"})
@Testcontainers
class TaskWakeIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	static final List<String> DONE = new CopyOnWriteArrayList<>();
	static final AtomicInteger RUNNING = new AtomicInteger();
	static final AtomicInteger MOST = new AtomicInteger();
	static volatile CountDownLatch release = new CountDownLatch(0);
	static volatile CountDownLatch blocked = new CountDownLatch(0);

	@TestConfiguration
	static class Handlers {

		@Bean
		TaskHandler waited() {
			return new TaskHandler() {
				@Override public String kind() { return "TEST_WAITED"; }
				@Override public boolean interactive() { return true; }
				@Override public void handle(Map<String, String> payload) throws Exception {
					MOST.accumulateAndGet(RUNNING.incrementAndGet(), Math::max);
					try { Thread.sleep(20); }
					finally { RUNNING.decrementAndGet(); }
					DONE.add(payload.get("value"));
				}
			};
		}

		@Bean
		TaskHandler slow() {
			return new TaskHandler() {
				@Override public String kind() { return "TEST_SLOW"; }
				@Override public void handle(Map<String, String> payload) throws Exception {
					blocked.countDown();
					release.await(30, TimeUnit.SECONDS);
					DONE.add(payload.get("value"));
				}
			};
		}
	}

	@Autowired private TaskQueue queue;
	@Autowired private TaskWorker worker;
	@Autowired private PlatformTransactionManager transactionManager;

	@BeforeEach
	void started() {
		// Nothing starts before the first poll, so work never runs while the application is still starting.
		worker.poll();
		DONE.clear();
		MOST.set(0);
	}

	@Test
	void aTaskStartsWhenItsTransactionCommitsAndNotBefore() {
		var transactions = new TransactionTemplate(transactionManager);
		transactions.executeWithoutResult(status -> {
			queue.enqueue("TEST_WAITED", "commit", Map.of("value", "committed"));
			pause(300);
			assertThat(DONE).isEmpty();
		});
		until(() -> DONE.contains("committed"));

		transactions.executeWithoutResult(status -> {
			queue.enqueue("TEST_WAITED", "rollback", Map.of("value", "rolled back"));
			status.setRollbackOnly();
		});
		queue.enqueue("TEST_WAITED", "later", Map.of("value", "delayed"), Duration.ofHours(1), 3);
		pause(300);
		assertThat(DONE).containsExactly("committed");
	}

	@Test
	void aFinishedTaskMakesRoomForTheNextWithinTheLimit() {
		for (int i = 0; i < 12; i++) queue.enqueue("TEST_WAITED", "many-" + i, Map.of("value", "v" + i));

		until(() -> DONE.size() == 12);

		assertThat(DONE).doesNotHaveDuplicates();
		// Two at a time is the default for a kind.
		assertThat(MOST.get()).isLessThanOrEqualTo(2);
	}

	@Test
	void slowBackgroundWorkDoesNotHoldUpATaskSomeoneIsWaitingFor() throws Exception {
		release = new CountDownLatch(1);
		blocked = new CountDownLatch(1);
		queue.enqueue("TEST_SLOW", "slow", Map.of("value", "slow"));
		assertThat(blocked.await(20, TimeUnit.SECONDS)).isTrue();

		queue.enqueue("TEST_WAITED", "quick", Map.of("value", "quick"));

		until(() -> DONE.contains("quick"));
		assertThat(DONE).containsExactly("quick");
		release.countDown();
		until(() -> DONE.contains("slow"));
	}

	private static void until(BooleanSupplier done) {
		long limit = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (!done.getAsBoolean()) {
			assertThat(System.nanoTime()).as("still waiting, done: " + DONE).isLessThan(limit);
			pause(10);
		}
	}

	private static void pause(long millis) {
		try { Thread.sleep(millis); }
		catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
	}
}
