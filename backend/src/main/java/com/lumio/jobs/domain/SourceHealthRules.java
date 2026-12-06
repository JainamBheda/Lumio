package com.lumio.jobs.domain;

import java.time.Duration;
import java.time.Instant;

/** How healthy a job source is and how long to wait before syncing it again. */
public final class SourceHealthRules {

	/** Failed runs in a row from which a source counts as failing rather than degraded. */
	public static final int FAILING_AFTER = 3;
	/** The schedule doubles per failure up to this many doublings (×32), and never beyond a week. */
	private static final int MAX_DOUBLINGS = 5;
	private static final long MAX_INTERVAL_SECONDS = Duration.ofDays(7).toSeconds();

	public enum Health {
		/** Disabled by an operator. */
		PAUSED,
		/** Policy review not approved, so never fetched. */
		NOT_APPROVED,
		/** Approved but no run has finished yet. */
		NEVER_RUN,
		/** The last run succeeded and on schedule. */
		HEALTHY,
		/** The last run or two failed. */
		DEGRADED,
		/** {@link #FAILING_AFTER} or more failed runs in a row. */
		FAILING,
		/** No failure, but no success for over twice the sync interval. */
		STALE
	}

	private SourceHealthRules() {
	}

	public static Health health(boolean enabled, boolean approved, boolean anyRun, int consecutiveFailures,
			Instant lastSuccess, int intervalSeconds, Instant now) {
		if (!enabled) return Health.PAUSED;
		if (!approved) return Health.NOT_APPROVED;
		if (consecutiveFailures >= FAILING_AFTER) return Health.FAILING;
		if (consecutiveFailures > 0) return Health.DEGRADED;
		if (!anyRun || lastSuccess == null) return Health.NEVER_RUN;
		return lastSuccess.isBefore(now.minusSeconds(2L * intervalSeconds)) ? Health.STALE : Health.HEALTHY;
	}

	/** The interval doubled for each failure in a row, so a broken source is asked less often. */
	public static long effectiveIntervalSeconds(int intervalSeconds, int consecutiveFailures) {
		long factor = 1L << Math.min(MAX_DOUBLINGS, Math.max(0, consecutiveFailures));
		return Math.min(MAX_INTERVAL_SECONDS, Math.max(intervalSeconds, (long) intervalSeconds * factor));
	}
}
