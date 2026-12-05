package com.lumio.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.lumio.jobs.domain.SourceHealthRules.Health;

/** Source health labels and the failure backoff. */
class SourceHealthRulesTest {

	private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");
	private static final int SIX_HOURS = 21_600;

	@Test
	void healthFollowsApprovalFailuresAndAge() {
		assertThat(health(false, true, true, 0, NOW)).isEqualTo(Health.PAUSED);
		assertThat(health(true, false, false, 0, null)).isEqualTo(Health.NOT_APPROVED);
		assertThat(health(true, true, false, 0, null)).isEqualTo(Health.NEVER_RUN);
		assertThat(health(true, true, true, 0, NOW.minusSeconds(3600))).isEqualTo(Health.HEALTHY);
		assertThat(health(true, true, true, 1, NOW.minusSeconds(3600))).isEqualTo(Health.DEGRADED);
		assertThat(health(true, true, true, 3, null)).isEqualTo(Health.FAILING);
		assertThat(health(true, true, true, 0, NOW.minusSeconds(2L * SIX_HOURS + 1))).isEqualTo(Health.STALE);
	}

	@Test
	void eachFailureDoublesTheWaitUpToAWeek() {
		assertThat(SourceHealthRules.effectiveIntervalSeconds(SIX_HOURS, 0)).isEqualTo(SIX_HOURS);
		assertThat(SourceHealthRules.effectiveIntervalSeconds(SIX_HOURS, 1)).isEqualTo(2L * SIX_HOURS);
		assertThat(SourceHealthRules.effectiveIntervalSeconds(SIX_HOURS, 3)).isEqualTo(8L * SIX_HOURS);
		assertThat(SourceHealthRules.effectiveIntervalSeconds(SIX_HOURS, 40)).isEqualTo(7L * 86_400);
		assertThat(SourceHealthRules.effectiveIntervalSeconds(3600, 5)).isEqualTo(32L * 3600);
	}

	private static Health health(boolean enabled, boolean approved, boolean anyRun, int failures, Instant lastSuccess) {
		return SourceHealthRules.health(enabled, approved, anyRun, failures, lastSuccess, SIX_HOURS, NOW);
	}
}
