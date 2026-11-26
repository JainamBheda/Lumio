package com.lumio.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.lumio.auth.domain.EmailAddress;
import com.lumio.auth.domain.PasswordPolicy;
import com.lumio.auth.infrastructure.InMemoryAuthRateLimiter;
import com.lumio.auth.infrastructure.SecureRandomAuthTokenGenerator;
import com.lumio.auth.infrastructure.Sha256AuthTokenHasher;

/** Fast checks for pure auth rules and in-process security helpers. */
class AuthDomainTest {

	@Test
	void emailIsNormalizedAndValidated() {
		assertThat(EmailAddress.normalize("  Student@Example.COM ")).isEqualTo("student@example.com");
		assertThat(EmailAddress.isValid("student@example.com")).isTrue();
		assertThat(EmailAddress.isValid("missing-at-sign.example.com")).isFalse();
		assertThat(EmailAddress.isValid("a@b.c")).isTrue();
		assertThat(EmailAddress.isValid(null)).isFalse();
	}

	@Test
	void passwordPolicyRequiresLengthLetterAndDigit() {
		assertThat(PasswordPolicy.isValid("Short12")).isFalse();
		assertThat(PasswordPolicy.isValid("letters-only-password")).isFalse();
		assertThat(PasswordPolicy.isValid("123456789012")).isFalse();
		assertThat(PasswordPolicy.isValid("StudentPass123")).isTrue();
	}

	@Test
	void rawTokensAreUniqueAndOnlyHashesAreDerivable() {
		SecureRandomAuthTokenGenerator generator = new SecureRandomAuthTokenGenerator();
		Sha256AuthTokenHasher hasher = new Sha256AuthTokenHasher();

		Set<String> rawTokens = new HashSet<>();
		for (int index = 0; index < 20; index++) {
			rawTokens.add(generator.generate());
		}

		assertThat(rawTokens).hasSize(20);
		assertThat(rawTokens).allSatisfy(token -> {
			assertThat(token).doesNotContain("=", "+", "/");
			assertThat(hasher.hash(token)).hasSize(64).doesNotContain(token);
		});
		assertThat(hasher.hash("same-token")).isEqualTo(hasher.hash("same-token"));
	}

	@Test
	void rateLimiterRefusesAfterLimitAndRecoversWhenWindowPasses() {
		MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
		InMemoryAuthRateLimiter limiter = new InMemoryAuthRateLimiter(clock);
		Duration window = Duration.ofMinutes(15);

		assertThat(limiter.tryAcquire("login", "203.0.113.10", 2, window).allowed()).isTrue();
		assertThat(limiter.tryAcquire("login", "203.0.113.10", 2, window).allowed()).isTrue();
		InMemoryAuthRateLimiter.Decision denied = limiter.tryAcquire("login", "203.0.113.10", 2, window);
		assertThat(denied.allowed()).isFalse();
		assertThat(denied.retryAfter()).isPositive();

		clock.advance(Duration.ofMinutes(16));
		assertThat(limiter.tryAcquire("login", "203.0.113.10", 2, window).allowed()).isTrue();
		assertThat(limiter.tryAcquire("login", "203.0.113.11", 2, window).allowed()).isTrue();
	}

	private static final class MutableClock extends Clock {

		private Instant now;

		private MutableClock(Instant now) {
			this.now = now;
		}

		private void advance(Duration amount) {
			now = now.plus(amount);
		}

		@Override
		public ZoneId getZone() {
			return UTC_ZONE;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}

	}

	private static final ZoneId UTC_ZONE = ZoneId.of("UTC");

}
