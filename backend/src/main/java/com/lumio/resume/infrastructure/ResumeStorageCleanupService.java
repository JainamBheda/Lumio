package com.lumio.resume.infrastructure;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.lumio.resume.api.ResumeMetadataService;
import com.lumio.resume.api.ResumeProperties;

/** Retries private-object deletion from a durable database outbox. */
@Service
public class ResumeStorageCleanupService {
	private static final Logger log = LoggerFactory.getLogger(ResumeStorageCleanupService.class);
	private final ResumeStorageCleanupRepository cleanup;
	private final ResumeStorageRegistry storage;
	private final ResumeMetadataService metadata;
	private final ResumeProperties properties;
	private final ResumeUploadRateLimiter rateLimiter;
	private final Clock clock;

	public ResumeStorageCleanupService(ResumeStorageCleanupRepository cleanup, ResumeStorageRegistry storage,
			ResumeMetadataService metadata, ResumeProperties properties, ResumeUploadRateLimiter rateLimiter,
			Clock authClock) {
		this.cleanup = cleanup;
		this.storage = storage;
		this.metadata = metadata;
		this.properties = properties;
		this.rateLimiter = rateLimiter;
		this.clock = authClock;
	}

	@Scheduled(fixedDelayString = "${lumio.resume.cleanup-delay:PT1M}")
	public void scheduledCleanup() {
		metadata.stageExpiredUploads(clock.instant().minus(properties.pendingTimeout()));
		rateLimiter.pruneExpired();
		processDue();
	}

	public void processDue() {
		List<ResumeStorageCleanupEntity> due = cleanup.findTop50ByNextAttemptAtLessThanEqualOrderByCreatedAtAsc(clock.instant());
		for (ResumeStorageCleanupEntity entry : due) {
			try {
				storage.forProvider(entry.storageProvider()).delete(entry.objectKey());
				cleanup.deleteById(entry.id());
			} catch (Exception exception) {
				int retry = Math.min(entry.attempts() + 1, 10);
				long minutes = Math.min(1L << Math.min(retry, 8), 24L * 60);
				entry.retryAt(clock.instant().plus(minutes, ChronoUnit.MINUTES));
				cleanup.save(entry);
				log.warn("Resume object cleanup will retry (provider={}, failure={})",
						entry.storageProvider(), exception.getClass().getSimpleName());
			}
		}
	}
}
