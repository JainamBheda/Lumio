package com.lumio.auth.infrastructure;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.stereotype.Component;

/**
 * Fixed-window request counter keyed by bucket and client address.
 *
 * <p>This process-local limiter is suitable for a single backend instance. A
 * multi-instance deployment should replace it with a shared store while keeping
 * the same {@link Decision} contract. Client addresses come from the servlet
 * container, not spoofable forwarding headers.
 */
@Component
public class InMemoryAuthRateLimiter {

	private final ConcurrentMap<String, Deque<Instant>> events = new ConcurrentHashMap<>();

	private final Clock clock;

	public InMemoryAuthRateLimiter(Clock clock) {
		this.clock = clock;
	}

	public Decision tryAcquire(String bucket, String clientId, int limit, Duration window) {
		if (limit <= 0 || window.isZero() || window.isNegative()) {
			return Decision.deny(window);
		}

		String key = bucket + "|" + clientId;
		Instant now = clock.instant();
		Deque<Instant> timestamps = events.computeIfAbsent(key, ignored -> new ArrayDeque<>());

		synchronized (timestamps) {
			while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(now.minus(window))) {
				timestamps.pollFirst();
			}
			if (timestamps.size() >= limit) {
				InstantRetry retry = firstRetry(timestamps, now, window);
				return Decision.deny(retry.duration());
			}
			timestamps.addLast(now);
			return Decision.allow();
		}
	}

	/** Forgets clients that have been quiet for longer than any window. */
	@org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
	public void prune() {
		Instant cutoff = clock.instant().minus(Duration.ofHours(24));
		events.entrySet().removeIf(entry -> {
			synchronized (entry.getValue()) {
				return entry.getValue().isEmpty() || entry.getValue().peekLast().isBefore(cutoff);
			}
		});
	}

	/** Clears counters; intended for tests and process restarts only. */
	public void clear() {
		events.clear();
	}

	private static InstantRetry firstRetry(Deque<Instant> timestamps, Instant now, Duration window) {
		Instant oldest = timestamps.peekFirst();
		if (oldest == null) {
			return new InstantRetry(window);
		}
		Duration remaining = Duration.between(now, oldest.plus(window));
		return new InstantRetry(remaining.isPositive() ? remaining : Duration.ofSeconds(1));
	}

	/** Whether the request is within budget and, if not, when to retry. */
	public record Decision(boolean allowed, Duration retryAfter) {

		private static Decision allow() {
			return new Decision(true, Duration.ZERO);
		}

		private static Decision deny(Duration retryAfter) {
			Duration delay = retryAfter.isPositive() ? retryAfter : Duration.ofSeconds(1);
			return new Decision(false, delay);
		}

	}

	private record InstantRetry(Duration duration) {
	}

}
