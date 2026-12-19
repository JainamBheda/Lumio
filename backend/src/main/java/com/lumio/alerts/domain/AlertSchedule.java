package com.lumio.alerts.domain;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;

/** When alerts go out, and which listings count as new. Mornings in India, where Lumio's candidates are. */
public final class AlertSchedule {

	public enum Frequency { OFF, DAILY, WEEKLY }

	public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
	static final LocalTime MORNING = LocalTime.of(8, 0);
	/** The first email looks back a week, so it isn't empty on a quiet day. */
	static final Duration FIRST = Duration.ofDays(7);
	/** Looked at again, for a job sync that finished late. Listings already sent are left out by their id. */
	static final Duration OVERLAP = Duration.ofDays(1);
	/** Alerts turned back on after a long time don't dig up old listings. */
	static final Duration LONGEST = Duration.ofDays(14);

	private AlertSchedule() { }

	/** The next morning after {@code now}; for weekly alerts the next Monday morning. Null when alerts are off. */
	public static Instant next(Frequency frequency, Instant now) {
		if (frequency == Frequency.OFF) return null;
		ZonedDateTime morning = now.atZone(ZONE).with(MORNING);
		if (frequency == Frequency.WEEKLY) morning = morning.with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
		if (!morning.toInstant().isAfter(now)) morning = morning.plusDays(frequency == Frequency.WEEKLY ? 7 : 1);
		return morning.toInstant();
	}

	/** Listings Lumio first saw after this moment are new to the candidate. */
	public static Instant newSince(Instant lastSearch, Instant now) {
		if (lastSearch == null) return now.minus(FIRST);
		Instant since = lastSearch.minus(OVERLAP);
		Instant oldest = now.minus(LONGEST);
		return since.isBefore(oldest) ? oldest : since;
	}
}
