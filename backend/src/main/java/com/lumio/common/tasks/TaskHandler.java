package com.lumio.common.tasks;

import java.time.Duration;
import java.util.Map;

/**
 * Runs one kind of background task. Modules implement this in their own packages; {@link TaskWorker} finds every
 * handler bean, so {@code common} never depends on a product module.
 *
 * <p>A handler must be safe to run twice for the same task: a task whose lease lapses (the process stopped, or the
 * handler took longer than {@link #lease()}) is run again.
 */
public interface TaskHandler {

	/** The task kind this handler runs, at most 40 characters. */
	String kind();

	/** Throwing schedules a retry with backoff until the task's attempts are used up. */
	void handle(Map<String, String> payload) throws Exception;

	/** Tasks of this kind run at the same time in one process. */
	default int concurrency() {
		return 2;
	}

	/**
	 * Whether someone is watching a page for the result. These tasks run on threads of their own, so slow background
	 * work never keeps them waiting.
	 */
	default boolean interactive() {
		return false;
	}

	/** How long a run may take before another worker may take it over. */
	default Duration lease() {
		return Duration.ofMinutes(5);
	}
}
