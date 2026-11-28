package com.lumio.resume.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import com.lumio.resume.api.ResumeProperties;

class ResumeUploadRateLimiterTest {
	@Test
	void appliesConfiguredPerOwnerWindowAndResetsAfterExpiration() {
		Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
		ResumeProperties properties = new ResumeProperties(DataSize.ofMegabytes(10), 2,
				Duration.ofHours(1), Duration.ofMinutes(1), Duration.ofMinutes(15), 200,
				DataSize.ofMegabytes(10), 1_000_000, Duration.ofSeconds(20));
		ResumeUploadRateLimiter limiter = new ResumeUploadRateLimiter(properties, clock);
		UUID firstUser = UUID.randomUUID();
		UUID otherUser = UUID.randomUUID();

		assertThat(limiter.tryAcquire(firstUser)).isTrue();
		assertThat(limiter.tryAcquire(firstUser)).isTrue();
		assertThat(limiter.tryAcquire(firstUser)).isFalse();
		assertThat(limiter.tryAcquire(otherUser)).isTrue();
	}
}
