package com.lumio.common.tasks;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Claims due tasks with {@code FOR UPDATE SKIP LOCKED}, so several processes can share the queue, and runs them
 * on a small pool. A finished task is deleted; a failed one waits longer after each attempt and is kept as FAILED
 * once its attempts are used up. Tasks with the same key never run at the same time.
 */
@Component
public class TaskWorker {

	private static final Logger log = LoggerFactory.getLogger(TaskWorker.class);
	private static final TypeReference<Map<String, String>> PAYLOAD = new TypeReference<>() { };

	private final JdbcTemplate jdbc;
	private final ObjectMapper mapper;
	private final MeterRegistry metrics;
	private final Map<String, TaskHandler> handlers = new HashMap<>();
	private final Map<String, AtomicInteger> running = new ConcurrentHashMap<>();
	/** Null runs tasks on the polling thread. */
	private final ExecutorService workers;

	public TaskWorker(JdbcTemplate jdbc, ObjectMapper mapper, MeterRegistry metrics, List<TaskHandler> handlers,
			@Value("${lumio.tasks.workers:4}") int workers) {
		this.jdbc = jdbc;
		this.mapper = mapper;
		this.metrics = metrics;
		for (TaskHandler handler : handlers) {
			if (this.handlers.putIfAbsent(handler.kind(), handler) != null) {
				throw new IllegalStateException("Two task handlers for kind " + handler.kind());
			}
			running.put(handler.kind(), new AtomicInteger());
		}
		this.workers = workers <= 0 ? null : Executors.newFixedThreadPool(Math.min(workers, 32), threads());
	}

	@PreDestroy
	void stop() {
		// Interrupted tasks keep their RUNNING row; their leases lapse and another poll runs them again.
		if (workers != null) workers.shutdownNow();
	}

	@Scheduled(fixedDelayString = "${lumio.tasks.poll-ms:2000}", initialDelayString = "${lumio.tasks.initial-delay-ms:10000}")
	public void poll() {
		try {
			recoverLapsedLeases();
			for (TaskHandler handler : handlers.values()) {
				int free = handler.concurrency() - running.get(handler.kind()).get();
				if (free <= 0) continue;
				for (Claimed task : claim(handler, free, false)) {
					running.get(handler.kind()).incrementAndGet();
					Runnable run = () -> {
						try { execute(handler, task); }
						finally { running.get(handler.kind()).decrementAndGet(); }
					};
					if (workers == null) run.run();
					else {
						try { workers.execute(run); }
						catch (RejectedExecutionException exception) {
							running.get(handler.kind()).decrementAndGet();
							// Shutting down: the lease lapses and another process takes the task.
						}
					}
				}
			}
		}
		catch (RuntimeException exception) {
			log.error("Background task poll failed ({})", exception.getClass().getName(), exception);
		}
	}

	/**
	 * Runs every waiting task now on the calling thread, delayed ones included, until none are left. Tasks a handler
	 * adds while running are run too. For tests and one-off operations; returns how many ran.
	 */
	public int drain() {
		int ran = 0;
		boolean any = true;
		while (any) {
			any = false;
			recoverLapsedLeases();
			for (TaskHandler handler : handlers.values()) {
				for (Claimed task : claim(handler, 50, true)) {
					execute(handler, task);
					ran++;
					any = true;
				}
			}
		}
		return ran;
	}

	private record Claimed(UUID id, String key, String payload, int attempts, int maxAttempts) { }

	private List<Claimed> claim(TaskHandler handler, int limit, boolean ignoreDelay) {
		long leaseSeconds = Math.max(10, handler.lease().toSeconds());
		return jdbc.query("UPDATE background_tasks SET status='RUNNING', attempts=attempts+1, "
						+ "locked_until=clock_timestamp() + make_interval(secs => ?) WHERE id IN ("
						+ "SELECT t.id FROM background_tasks t WHERE t.kind=? AND t.status='PENDING' "
						+ "AND (? OR t.run_after <= clock_timestamp()) "
						+ "AND NOT EXISTS (SELECT 1 FROM background_tasks r WHERE r.kind=t.kind AND r.dedupe_key=t.dedupe_key "
						+ "AND r.status='RUNNING') ORDER BY t.run_after LIMIT ? FOR UPDATE SKIP LOCKED) "
						+ "RETURNING id, dedupe_key, payload::text, attempts, max_attempts",
				(rs, n) -> new Claimed(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getInt(5)),
				(double) leaseSeconds, handler.kind(), ignoreDelay, limit);
	}

	private void execute(TaskHandler handler, Claimed task) {
		long started = System.nanoTime();
		try {
			handler.handle(mapper.readValue(task.payload(), PAYLOAD));
			jdbc.update("DELETE FROM background_tasks WHERE id=?", task.id());
			metrics.counter("lumio.tasks.completed", "kind", handler.kind()).increment();
			metrics.timer("lumio.tasks.duration", "kind", handler.kind())
					.record(java.time.Duration.ofNanos(System.nanoTime() - started));
		}
		catch (Exception exception) {
			if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
			// Class names only: a message could carry candidate data.
			String error = exception.getClass().getSimpleName();
			boolean exhausted = task.attempts() >= task.maxAttempts();
			metrics.counter("lumio.tasks.failed", "kind", handler.kind(), "final", String.valueOf(exhausted)).increment();
			log.warn("Background task failed (kind={}, taskId={}, attempt={}, final={}, failure={})", handler.kind(),
					task.id(), task.attempts(), exhausted, exception.getClass().getName());
			log.debug("Background task failure detail", exception);
			try {
				if (exhausted) {
					jdbc.update("UPDATE background_tasks SET status='FAILED', locked_until=NULL, last_error=? WHERE id=?",
							error, task.id());
				}
				else {
					retryLater(task, error);
				}
			}
			catch (RuntimeException recordFailure) {
				log.error("Background task outcome could not be recorded (taskId={}, failure={})", task.id(),
						recordFailure.getClass().getName());
			}
		}
	}

	/** Back to waiting with backoff, unless a newer task with the same key is waiting already and covers it. */
	private void retryLater(Claimed task, String error) {
		long delaySeconds = Math.min(3600L, 30L << Math.min(7, Math.max(0, task.attempts() - 1)));
		int updated = jdbc.update("UPDATE background_tasks t SET status='PENDING', locked_until=NULL, last_error=?, "
				+ "run_after=clock_timestamp() + make_interval(secs => ?) WHERE id=? AND NOT EXISTS (SELECT 1 FROM "
				+ "background_tasks p WHERE p.kind=t.kind AND p.dedupe_key=t.dedupe_key AND p.status='PENDING')",
				error, (double) delaySeconds, task.id());
		if (updated == 0) jdbc.update("DELETE FROM background_tasks WHERE id=?", task.id());
	}

	/** Runs whose process stopped: back to waiting, or failed when out of attempts. Old failures are removed. */
	private void recoverLapsedLeases() {
		jdbc.update("DELETE FROM background_tasks t WHERE t.status='RUNNING' AND t.locked_until < clock_timestamp() "
				+ "AND EXISTS (SELECT 1 FROM background_tasks p WHERE p.kind=t.kind AND p.dedupe_key=t.dedupe_key "
				+ "AND p.status='PENDING')");
		int recovered = jdbc.update("UPDATE background_tasks SET status=CASE WHEN attempts >= max_attempts THEN 'FAILED' "
				+ "ELSE 'PENDING' END, locked_until=NULL, last_error='LeaseExpired', run_after=clock_timestamp() "
				+ "WHERE status='RUNNING' AND locked_until < clock_timestamp()");
		if (recovered > 0) log.warn("Recovered {} background task(s) whose lease lapsed", recovered);
		jdbc.update("DELETE FROM background_tasks WHERE status='FAILED' AND updated_at < clock_timestamp() - interval '30 days'");
	}

	private static ThreadFactory threads() {
		AtomicInteger number = new AtomicInteger();
		return task -> {
			Thread thread = new Thread(task, "task-worker-" + number.incrementAndGet());
			thread.setDaemon(true);
			return thread;
		};
	}
}
