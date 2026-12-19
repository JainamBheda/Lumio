package com.lumio.common.tasks;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

/**
 * Adds durable background tasks to PostgreSQL. A task added inside a transaction exists only if that transaction
 * commits, so work is never queued for a change that was rolled back.
 */
@Service
public class TaskQueue {

	public static final int MAX_KIND = 40;
	public static final int MAX_KEY = 160;

	private final JdbcTemplate jdbc;
	private final ObjectMapper mapper;
	private final ApplicationEventPublisher events;

	public TaskQueue(JdbcTemplate jdbc, ObjectMapper mapper, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.mapper = mapper;
		this.events = events;
	}

	/** Queues a task to run now. See {@link #enqueue(String, String, Map, Duration, int)}. */
	public boolean enqueue(String kind, String key, Map<String, String> payload) {
		return enqueue(kind, key, payload, Duration.ZERO, 5);
	}

	/**
	 * Queues a task unless one of the same kind and key is already waiting, in which case nothing changes and
	 * false is returned. A task with the same key that is running does not block a new one: the new task runs
	 * after it, never at the same time.
	 */
	public boolean enqueue(String kind, String key, Map<String, String> payload, Duration delay, int maxAttempts) {
		if (kind == null || kind.isBlank() || kind.length() > MAX_KIND || key == null || key.isBlank()
				|| key.length() > MAX_KEY || maxAttempts < 1) {
			throw new IllegalArgumentException("A task needs a kind, a key and at least one attempt.");
		}
		String json = mapper.writeValueAsString(payload == null ? Map.of() : payload);
		boolean added = jdbc.update("INSERT INTO background_tasks(id,kind,dedupe_key,payload,run_after,max_attempts) "
						+ "VALUES (?,?,?,?::jsonb,clock_timestamp() + make_interval(secs => ?),?) "
						+ "ON CONFLICT (kind, dedupe_key) WHERE status='PENDING' DO NOTHING",
				UUID.randomUUID(), kind, key, json, Math.max(0, delay.toMillis()) / 1000.0, maxAttempts) == 1;
		if (added && delay.toMillis() <= 0) events.publishEvent(new TaskQueued(kind));
		return added;
	}

	/** Whether a task of this kind and key is waiting or running. */
	public boolean outstanding(String kind, String key) {
		Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM background_tasks WHERE kind=? AND dedupe_key=? "
				+ "AND status IN ('PENDING','RUNNING'))", Boolean.class, kind, key);
		return Boolean.TRUE.equals(exists);
	}

	/** Tasks of a kind that are waiting or running, for tests and operations. */
	public int outstanding(String kind) {
		Integer count = jdbc.queryForObject(
				"SELECT count(*) FROM background_tasks WHERE kind=? AND status IN ('PENDING','RUNNING')", Integer.class, kind);
		return count == null ? 0 : count;
	}
}
