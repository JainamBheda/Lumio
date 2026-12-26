package com.lumio.jobs.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Public operational boundary used by admin adapters. */
public interface IngestionOperations {
	/** Runs a manual sync to completion before returning. */
	UUID trigger(UUID sourceId);
	/** Starts a manual sync in the background and returns its run, already RUNNING, once the source is locked. */
	UUID start(UUID sourceId);
	UUID retry(UUID runId);
	List<RunSummary> list(UUID sourceId,String status,Instant from,Instant to,int page,int size);
	RunSummary get(UUID id);
	/** Scheduled and manual runs that failed since the source's last successful run. Retries are part of the run they retry. */
	int consecutiveFailures(UUID sourceId);
	/** The same for many sources in one read; a source with none is left out. */
	java.util.Map<UUID,Integer> consecutiveFailures(java.util.Collection<UUID> sourceIds);
	public record RunSummary(UUID id,UUID sourceId,String sourceName,String triggerType,String status,Instant startedAt,Instant completedAt,Long durationMs,int discovered,int processed,int created,int updated,int skipped,int failed,int retryCount,int maxRetries,String errorSummary,int closed,int rateLimitResponses) {}
}
