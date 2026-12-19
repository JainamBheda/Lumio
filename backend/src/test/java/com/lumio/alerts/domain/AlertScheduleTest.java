package com.lumio.alerts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.lumio.alerts.domain.AlertSchedule.Frequency;

class AlertScheduleTest {

	/** 08:00 in India is 02:30 UTC. 2026-12-21 is a Monday. */
	private static final Instant MONDAY_MORNING = Instant.parse("2026-12-21T02:30:00Z");

	@Test
	void dailyAlertsGoOutTheNextMorningInIndia() {
		assertThat(AlertSchedule.next(Frequency.DAILY, Instant.parse("2026-12-19T10:00:00Z"))).isEqualTo("2026-12-20T02:30:00Z");
		// Just after midnight in India, which is still the evening before in UTC.
		assertThat(AlertSchedule.next(Frequency.DAILY, Instant.parse("2026-12-19T19:00:00Z"))).isEqualTo("2026-12-20T02:30:00Z");
		assertThat(AlertSchedule.next(Frequency.DAILY, MONDAY_MORNING)).isEqualTo("2026-12-22T02:30:00Z");
		assertThat(AlertSchedule.next(Frequency.DAILY, MONDAY_MORNING.minusSeconds(1))).isEqualTo(MONDAY_MORNING);
	}

	@Test
	void weeklyAlertsGoOutOnMondayMorning() {
		assertThat(AlertSchedule.next(Frequency.WEEKLY, Instant.parse("2026-12-19T10:00:00Z"))).isEqualTo(MONDAY_MORNING);
		assertThat(AlertSchedule.next(Frequency.WEEKLY, MONDAY_MORNING.minusSeconds(1))).isEqualTo(MONDAY_MORNING);
		assertThat(AlertSchedule.next(Frequency.WEEKLY, MONDAY_MORNING)).isEqualTo("2026-12-28T02:30:00Z");
		assertThat(AlertSchedule.next(Frequency.OFF, MONDAY_MORNING)).isNull();
	}

	@Test
	void newMeansSinceTheLastEmailWithinLimits() {
		Instant now = Instant.parse("2026-12-19T02:30:00Z");
		assertThat(AlertSchedule.newSince(null, now)).isEqualTo("2026-12-12T02:30:00Z");
		assertThat(AlertSchedule.newSince(Instant.parse("2026-12-18T02:30:00Z"), now)).isEqualTo("2026-12-17T02:30:00Z");
		assertThat(AlertSchedule.newSince(Instant.parse("2026-12-12T02:30:00Z"), now)).isEqualTo("2026-12-11T02:30:00Z");
		assertThat(AlertSchedule.newSince(Instant.parse("2026-01-01T00:00:00Z"), now)).isEqualTo("2026-12-05T02:30:00Z");
	}
}
