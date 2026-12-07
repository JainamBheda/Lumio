package com.lumio.outreach.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * How fast a candidate's emails go out: at most {@code dailyLimit} in any 24 hours, a random gap between
 * {@code minSpacing} and {@code maxSpacing} after each one, and at most {@code recipientLimit} emails to one address
 * from all candidates together within {@code recipientWindow}.
 */
public record SendPolicy(int dailyLimit, Duration minSpacing, Duration maxSpacing, int recipientLimit,
		Duration recipientWindow) {

	public static final Duration DAY = Duration.ofHours(24);

	public SendPolicy {
		if (dailyLimit < 1 || recipientLimit < 1) throw new IllegalArgumentException("Limits must be at least 1");
		if (minSpacing.isNegative() || maxSpacing.compareTo(minSpacing) < 0) {
			throw new IllegalArgumentException("Spacing must be a range of zero or more seconds");
		}
	}

	/**
	 * When the next email may go out if the daily limit is reached, or empty when it may go now.
	 *
	 * @param attempts this candidate's send attempts, in any order
	 */
	public Optional<Instant> dailyLimitUntil(List<Instant> attempts, Instant now) {
		List<Instant> recent = attempts.stream().filter(at -> at.isAfter(now.minus(DAY))).sorted().toList();
		if (recent.size() < dailyLimit) return Optional.empty();
		// The window frees up when enough of the oldest attempts fall out of it.
		return Optional.of(recent.get(recent.size() - dailyLimit).plus(DAY));
	}

	/** Sends counted for today's figure. */
	public int sentInLastDay(List<Instant> attempts, Instant now) {
		return (int) attempts.stream().filter(at -> at.isAfter(now.minus(DAY))).count();
	}

	/** The gap before the next email, so a queue never goes out at machine speed. */
	public Duration spacing(RandomGenerator random) {
		long min = minSpacing.toMillis();
		long max = maxSpacing.toMillis();
		return Duration.ofMillis(max == min ? min : random.nextLong(min, max + 1));
	}

	/** Whether one more email may go to an address that had {@code recent} emails within the window. */
	public boolean recipientAllowed(int recent) {
		return recent < recipientLimit;
	}
}
