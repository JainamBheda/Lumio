package com.lumio.outreach.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** How often a candidate may follow up one email: at most {@code max} times, each {@code gap} after the last email. */
public record FollowUpPolicy(int max, Duration gap) {

	public FollowUpPolicy {
		if (max < 0 || gap.isNegative()) throw new IllegalArgumentException("Follow-up limits can't be negative");
	}

	/** The earliest time for the next follow-up, or empty when there are none left. */
	public Optional<Instant> nextFrom(Instant lastSentAt, int followUpsSent) {
		return lastSentAt == null || followUpsSent >= max ? Optional.empty() : Optional.of(lastSentAt.plus(gap));
	}
}
