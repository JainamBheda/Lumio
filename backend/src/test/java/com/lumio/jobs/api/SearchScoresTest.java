package com.lumio.jobs.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class SearchScoresTest {

	private final MovingClock clock = new MovingClock();
	private final SearchScores scores = new SearchScores(clock, 2);
	private final UUID listing = UUID.randomUUID();

	@Test
	void aScoreIsUsedOnlyForTheContentItCameFrom() {
		UUID candidate = UUID.randomUUID();
		scores.of(candidate, "facts-1").put(listing, score(10L));

		assertThat(scores.of(candidate, "facts-1").get(listing, 10L)).isEqualTo(score(10L));
		assertThat(scores.of(candidate, "facts-1").get(listing, 11L)).isNull();
		assertThat(scores.of(candidate, "facts-1").get(listing, null)).isNull();
		assertThat(scores.of(UUID.randomUUID(), "facts-1").get(listing, 10L)).isNull();
		assertThat(scores.of(candidate, "facts-2").get(listing, 10L)).isNull();
	}

	@Test
	void aScoreWithNoContentStampIsNotKept() {
		UUID candidate = UUID.randomUUID();
		scores.of(candidate, "facts").put(listing, score(null));
		assertThat(scores.of(candidate, "facts").get(listing, null)).isNull();
	}

	@Test
	void forgetsIdleCandidatesAndTheLeastRecentPastTheLimit() {
		UUID first = UUID.randomUUID();
		UUID second = UUID.randomUUID();
		scores.of(first, "f").put(listing, score(1L));
		scores.of(second, "f").put(listing, score(1L));
		scores.of(first, "f");
		scores.of(UUID.randomUUID(), "f");
		assertThat(scores.of(first, "f").get(listing, 1L)).isNotNull();
		assertThat(scores.of(second, "f").get(listing, 1L)).isNull();

		clock.now = clock.now.plus(SearchScores.IDLE).plus(Duration.ofSeconds(1));
		assertThat(scores.of(first, "f").get(listing, 1L)).isNull();
	}

	private static SearchScores.Score score(Long analysedAt) {
		return new SearchScores.Score("ELIGIBLE", 80, false, analysedAt);
	}

	private static final class MovingClock extends Clock {
		private Instant now = Instant.parse("2026-12-26T10:00:00Z");
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId zone) { return this; }
		@Override public Instant instant() { return now; }
	}
}
