package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

class SendPolicyTest {

	private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");
	private final SendPolicy policy = new SendPolicy(3, Duration.ofSeconds(45), Duration.ofSeconds(150), 3, Duration.ofDays(7));

	@Test
	void theDailyLimitCountsARolling24HoursAndLiftsWhenTheOldestLeavesIt() {
		Instant a = NOW.minus(Duration.ofHours(20));
		Instant b = NOW.minus(Duration.ofHours(10));
		Instant c = NOW.minus(Duration.ofHours(1));
		Instant old = NOW.minus(Duration.ofHours(30));

		assertThat(policy.dailyLimitUntil(List.of(a, b, old), NOW)).isEmpty();
		assertThat(policy.dailyLimitUntil(List.of(c, a, b), NOW)).contains(a.plus(Duration.ofHours(24)));
		assertThat(policy.sentInLastDay(List.of(a, b, c, old), NOW)).isEqualTo(3);
		List<Instant> many = new ArrayList<>(List.of(a, b, c, NOW.minus(Duration.ofHours(5))));
		// Four in the window with a limit of three: the second oldest has to leave it first.
		assertThat(policy.dailyLimitUntil(many, NOW)).contains(b.plus(Duration.ofHours(24)));
	}

	@Test
	void eachGapIsRandomWithinTheRange() {
		Random random = new Random(7);
		for (int i = 0; i < 200; i++) {
			assertThat(policy.spacing(random)).isBetween(Duration.ofSeconds(45), Duration.ofSeconds(150));
		}
		assertThat(new SendPolicy(1, Duration.ZERO, Duration.ZERO, 1, Duration.ofDays(1)).spacing(random)).isZero();
	}

	@Test
	void oneAddressGetsAFewEmailsAWeekFromEveryoneTogether() {
		assertThat(policy.recipientAllowed(0)).isTrue();
		assertThat(policy.recipientAllowed(2)).isTrue();
		assertThat(policy.recipientAllowed(3)).isFalse();
	}

	@Test
	void limitsMustMakeSense() {
		assertThatThrownBy(() -> new SendPolicy(0, Duration.ZERO, Duration.ZERO, 1, Duration.ofDays(1)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SendPolicy(1, Duration.ofSeconds(10), Duration.ofSeconds(5), 1, Duration.ofDays(1)))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
