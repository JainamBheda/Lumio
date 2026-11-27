package com.lumio.resume.infrastructure;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.stereotype.Component;

import com.lumio.resume.api.ResumeProperties;

/** Per-account process-local fixed-window upload budget. */
@Component
public final class ResumeUploadRateLimiter {
	private final ConcurrentMap<UUID, Window> windows = new ConcurrentHashMap<>();
	private final ResumeProperties properties;
	private final Clock clock;

	public ResumeUploadRateLimiter(ResumeProperties properties, Clock authClock) {
		this.properties = properties;
		this.clock = authClock;
	}

	public boolean tryAcquire(UUID ownerId) {
		Instant now = clock.instant();
		AtomicBoolean allowed = new AtomicBoolean();
		windows.compute(ownerId, (ignored, current) -> {
			if (current == null || !now.isBefore(current.startedAt().plus(properties.uploadWindow()))) {
				allowed.set(true);
				return new Window(now, 1);
			}
			if (current.count() < properties.uploadLimit()) {
				allowed.set(true);
				return new Window(current.startedAt(), current.count() + 1);
			}
			return current;
		});
		return allowed.get();
	}

	public void pruneExpired() {
		Instant cutoff = clock.instant().minus(properties.uploadWindow().multipliedBy(2));
		windows.entrySet().removeIf(entry -> entry.getValue().startedAt().isBefore(cutoff));
	}

	public void clear() { windows.clear(); }

	private record Window(Instant startedAt, int count) { }
}
