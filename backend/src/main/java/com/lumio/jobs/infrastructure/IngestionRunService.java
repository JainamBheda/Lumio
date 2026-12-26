package com.lumio.jobs.infrastructure;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.jobs.api.IngestionOperations;
import com.lumio.jobs.api.MatchRefreshService;
import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.domain.SourceHealthRules;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;

/**
 * Durable execution history and a lease-based, cross-instance source lock.
 *
 * <p>Due sources are synced on a small worker pool, so a slow or failing source never holds up the rest.
 * A running sync renews its lock lease every heartbeat; if the process stops, the lease lapses within
 * minutes and the next poll records the interrupted run as failed.
 */
@Service
public class IngestionRunService implements IngestionOperations {
	private static final Logger log = LoggerFactory.getLogger(IngestionRunService.class);

	private final JdbcTemplate jdbc;
	private final JobSourceRepository sources;
	private final CompanyDirectoryService companies;
	private final JobIngestionService ingestion;
	private final MatchRefreshService matchRefresh;
	private final MeterRegistry metrics;
	private final String configuredSources;
	private final int maxRetries;
	private final long lockSeconds;
	/** Null runs every sync on the calling thread (tests set concurrency to 0 for determinism). */
	private final ExecutorService workers;
	/** Sources dispatched by this process and not finished yet, so one poll never queues a source twice. */
	private final Set<UUID> dispatched = ConcurrentHashMap.newKeySet();
	/** Runs executing in this process, whose locks the heartbeat keeps alive. */
	private final Set<UUID> activeRuns = ConcurrentHashMap.newKeySet();

	public IngestionRunService(JdbcTemplate jdbc, JobSourceRepository sources, CompanyDirectoryService companies,
			JobIngestionService ingestion, MatchRefreshService matchRefresh, MeterRegistry metrics,
			@Value("${lumio.jobs.sources:}") String configuredSources,
			@Value("${lumio.jobs.max-retries:3}") int maxRetries,
			@Value("${lumio.jobs.lock-seconds:300}") long lockSeconds,
			@Value("${lumio.jobs.sync-concurrency:3}") int concurrency) {
		this.jdbc=jdbc; this.sources=sources; this.companies=companies; this.ingestion=ingestion; this.matchRefresh=matchRefresh; this.metrics=metrics;
		this.configuredSources=configuredSources; this.maxRetries=Math.max(0,maxRetries); this.lockSeconds=Math.max(60,lockSeconds);
		this.workers = concurrency <= 0 ? null : Executors.newFixedThreadPool(Math.min(concurrency, 16), workerThreads());
	}

	@PreDestroy
	void stopWorkers() {
		// Interrupted runs keep their record; their leases lapse and the next start marks them failed.
		if (workers != null) workers.shutdownNow();
	}

	@Scheduled(fixedDelayString="${lumio.jobs.sync-delay-ms:60000}", initialDelayString="${lumio.jobs.initial-delay-ms:15000}")
	public void scheduleDueSources() {
		try {
			failInterruptedRuns();
			registerConfiguredSources();
			for (JobSourceEntity source:sources.findByEnabledTrueAndTermsReviewedTrue()) {
				if (source.provider()==JobSourceType.USER_SUBMITTED || dispatched.contains(source.id())) continue;
				int failures=consecutiveFailures(source.id());
				// A failing source waits twice as long after each failure, up to a week.
				long waitSeconds=SourceHealthRules.effectiveIntervalSeconds(source.ingestionIntervalSeconds(), failures);
				Integer recent=jdbc.queryForObject("SELECT count(*) FROM ingestion_runs WHERE source_id=? AND created_at>? AND status IN ('QUEUED','RUNNING','FAILED')",Integer.class,source.id(),ts(Instant.now().minusSeconds(waitSeconds)));
				if(recent!=null && recent>0) continue;
				if (source.lastSyncedAt()==null || source.lastSyncedAt().isBefore(Instant.now().minusSeconds(source.ingestionIntervalSeconds()))) {
					if (failures>=3) log.warn("Job source keeps failing, syncing again after backoff (sourceId={}, provider={}, consecutiveFailures={})", source.id(), source.provider(), failures);
					dispatchScheduled(source.id());
				}
			}
			closeExpired();
		}
		catch (RuntimeException exception) {
			// The poll runs again after its delay; one bad poll must not end the schedule.
			log.error("Job source poll failed ({})", exception.getClass().getName(), exception);
		}
	}

	@Scheduled(fixedDelayString="${lumio.jobs.retry-poll-ms:30000}", initialDelayString="${lumio.jobs.retry-poll-ms:30000}")
	public void retryDueRuns() {
		List<UUID> due=jdbc.query("SELECT id FROM ingestion_runs WHERE status='FAILED' AND retry_count < max_retries AND next_retry_at <= ? AND retry_claimed=false ORDER BY next_retry_at LIMIT 20", (rs,n)->UUID.fromString(rs.getString(1)), ts(Instant.now()));
		for (UUID id:due) dispatch(() -> {
			try { retry(id); }
			catch (ApiException exception) { log.debug("Retry skipped (runId={}, reason={})", id, exception.getMessage()); }
			catch (RuntimeException exception) { log.warn("Retry failed to start (runId={}, failure={})", id, exception.getClass().getName()); }
		});
	}

	/** Keeps the locks of syncs still running in this process from expiring. */
	@Scheduled(fixedDelayString="${lumio.jobs.lock-heartbeat-ms:60000}", initialDelayString="${lumio.jobs.lock-heartbeat-ms:60000}")
	public void renewLocks() {
		Timestamp until=ts(Instant.now().plusSeconds(lockSeconds));
		for (UUID runId:activeRuns) {
			try { jdbc.update("UPDATE ingestion_source_locks SET locked_until=? WHERE run_id=?",until,runId); }
			catch (RuntimeException exception) { log.warn("Lock renewal failed (runId={}, failure={})", runId, exception.getClass().getName()); }
		}
	}

	/** Closes listings whose source-stated closing date has passed. Their status history records it. */
	public int closeExpired() {
		int closed=jdbc.update("UPDATE jobs SET status='CLOSED' WHERE status='ACTIVE' AND expires_at IS NOT NULL AND expires_at <= ?",ts(Instant.now()));
		if(closed>0) metrics.counter("lumio.jobs.expired").increment(closed);
		return closed;
	}

	@Override public int consecutiveFailures(UUID sourceId) {
		Integer count=jdbc.queryForObject("SELECT count(*) FROM ingestion_runs WHERE source_id=? AND status='FAILED' AND trigger_type<>'RETRY' AND created_at > COALESCE((SELECT max(created_at) FROM ingestion_runs WHERE source_id=? AND status='COMPLETED'), '-infinity'::timestamptz)",Integer.class,sourceId,sourceId);
		return count==null?0:count;
	}

	@Override public java.util.Map<UUID,Integer> consecutiveFailures(java.util.Collection<UUID> sourceIds) {
		java.util.Map<UUID,Integer> failures=new java.util.HashMap<>();
		jdbc.query("""
				SELECT r.source_id, count(*) FROM ingestion_runs r
				LEFT JOIN (SELECT source_id, max(created_at) AS at FROM ingestion_runs WHERE status='COMPLETED' GROUP BY source_id) ok
				  ON ok.source_id=r.source_id
				WHERE r.source_id = ANY(?) AND r.status='FAILED' AND r.trigger_type<>'RETRY' AND (ok.at IS NULL OR r.created_at > ok.at)
				GROUP BY r.source_id""",
				(org.springframework.jdbc.core.RowCallbackHandler) rs -> failures.put(rs.getObject(1,UUID.class),rs.getInt(2)),
				(Object) sourceIds.toArray(UUID[]::new));
		return failures;
	}

	/** Runs a manual sync to completion on the calling thread. */
	@Override public UUID trigger(UUID sourceId) { return execute(sourceId,"MANUAL",0); }

	/**
	 * Starts a manual sync and returns as soon as it holds the source's lock, so the operator's request
	 * never waits on the provider. Refusals (disabled, unapproved, already syncing) are still immediate.
	 */
	@Override public UUID start(UUID sourceId) {
		if (workers==null) return trigger(sourceId);
		Started started=begin(sourceId,"MANUAL",0);
		try { workers.execute(() -> finish(started)); }
		catch (RejectedExecutionException exception) {
			abandon(started,"Sync workers are shutting down");
			throw conflict("The sync could not be started. Try again shortly.");
		}
		return started.runId();
	}

	@Override public UUID retry(UUID runId) {
		List<UUID> retryable=jdbc.query("SELECT source_id FROM ingestion_runs WHERE id=? AND status IN ('FAILED','PARTIAL_SUCCESS')", (rs,n)->UUID.fromString(rs.getString(1)),runId);
		if(retryable.isEmpty()) throw conflict("Only a failed run can be retried.");
		UUID sourceId=retryable.get(0);
		Integer count=jdbc.queryForObject("SELECT retry_count+1 FROM ingestion_runs WHERE id=?",Integer.class,runId);
		if(jdbc.update("UPDATE ingestion_runs SET retry_claimed=true,next_retry_at=NULL WHERE id=? AND retry_claimed=false",runId)==0) throw conflict("This run has already been retried.");
		return execute(sourceId,"RETRY",count==null?1:count);
	}
	@Override public List<RunSummary> list(UUID sourceId,String status,Instant from,Instant to,int page,int size) {
		return jdbc.query("SELECT id,source_id,source_name,trigger_type,status,started_at,completed_at,duration_ms,discovered,processed,created,updated,skipped,failed,retry_count,max_retries,error_summary,closed,rate_limit_responses FROM ingestion_runs WHERE (CAST(? AS uuid) IS NULL OR source_id=?) AND (CAST(? AS varchar) IS NULL OR status=?) AND (CAST(? AS timestamptz) IS NULL OR created_at>=?) AND (CAST(? AS timestamptz) IS NULL OR created_at<=?) ORDER BY created_at DESC LIMIT ? OFFSET ?",(rs,n)->map(rs),sourceId,sourceId,status,status,ts(from),ts(from),ts(to),ts(to),size,page*size);
	}
	@Override public RunSummary get(UUID id) {
		try { return jdbc.queryForObject("SELECT id,source_id,source_name,trigger_type,status,started_at,completed_at,duration_ms,discovered,processed,created,updated,skipped,failed,retry_count,max_retries,error_summary,closed,rate_limit_responses FROM ingestion_runs WHERE id=?",(rs,n)->map(rs),id); }
		catch (EmptyResultDataAccessException exception) { throw notFound("Ingestion run not found."); }
	}
	private static RunSummary map(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new RunSummary(UUID.fromString(rs.getString("id")),UUID.fromString(rs.getString("source_id")),rs.getString("source_name"),rs.getString("trigger_type"),rs.getString("status"),rs.getTimestamp("started_at")==null?null:rs.getTimestamp("started_at").toInstant(),rs.getTimestamp("completed_at")==null?null:rs.getTimestamp("completed_at").toInstant(),(Long)rs.getObject("duration_ms"),rs.getInt("discovered"),rs.getInt("processed"),rs.getInt("created"),rs.getInt("updated"),rs.getInt("skipped"),rs.getInt("failed"),rs.getInt("retry_count"),rs.getInt("max_retries"),rs.getString("error_summary"),rs.getInt("closed"),rs.getInt("rate_limit_responses"));
	}

	private void dispatchScheduled(UUID sourceId) {
		if (!dispatched.add(sourceId)) return;
		boolean queued=dispatch(() -> {
			try { execute(sourceId,"SCHEDULED",0); }
			catch (ApiException exception) { log.debug("Scheduled sync skipped (sourceId={}, reason={})", sourceId, exception.getMessage()); }
			catch (RuntimeException exception) { log.warn("Scheduled sync failed to start (sourceId={}, failure={})", sourceId, exception.getClass().getName()); }
			finally { dispatched.remove(sourceId); }
		});
		if (!queued) dispatched.remove(sourceId);
	}

	/** Runs the task on a worker, or inline when concurrency is off. One task's failure never reaches another. */
	private boolean dispatch(Runnable task) {
		if (workers==null) { task.run(); return true; }
		try { workers.execute(task); return true; }
		catch (RejectedExecutionException exception) { log.warn("Sync workers are shutting down; task not queued"); return false; }
	}

	private UUID execute(UUID sourceId,String trigger,int retryCount) {
		Started started=begin(sourceId,trigger,retryCount);
		finish(started);
		return started.runId();
	}

	private record Started(UUID runId, UUID sourceId, String sourceName, String provider, String trigger, int retryCount, Instant at) { }

	/** Records the run and takes the source's lock. Throws, leaving no running record, if either is refused. */
	private Started begin(UUID sourceId,String trigger,int retryCount) {
		JobSourceEntity source=sources.findById(sourceId).orElseThrow(() -> notFound("Job source not found."));
		if(!source.enabled() || !source.termsReviewed() || source.provider()==JobSourceType.USER_SUBMITTED) throw conflict("This source is not enabled for ingestion.");
		UUID runId=UUID.randomUUID(); Instant now=Instant.now(); String name=companies.name(source.companyId());
		jdbc.update("INSERT INTO ingestion_runs(id,source_id,source_name,trigger_type,status,retry_count,max_retries,created_at,updated_at) VALUES (?,?,?,?,'QUEUED',?,?,?,?)",runId,sourceId,name,trigger,retryCount,maxRetries,ts(now),ts(now));
		int acquired=jdbc.update("INSERT INTO ingestion_source_locks(source_id,run_id,locked_until) VALUES (?,?,?) ON CONFLICT(source_id) DO UPDATE SET run_id=excluded.run_id, locked_until=excluded.locked_until WHERE ingestion_source_locks.locked_until < ?",sourceId,runId,ts(now.plusSeconds(lockSeconds)),ts(now));
		if (acquired==0) { jdbc.update("UPDATE ingestion_runs SET status='CANCELLED',completed_at=?,error_summary='Source already has an active execution',updated_at=? WHERE id=?",ts(Instant.now()),ts(Instant.now()),runId); throw conflict("This source is already being synced."); }
		Instant started=Instant.now();
		try { jdbc.update("UPDATE ingestion_runs SET status='RUNNING',started_at=?,updated_at=? WHERE id=?",ts(started),ts(started),runId); }
		catch (RuntimeException exception) {
			// Free the source at once; the QUEUED record is closed as interrupted by the next poll.
			jdbc.update("DELETE FROM ingestion_source_locks WHERE source_id=? AND run_id=?",sourceId,runId);
			throw exception;
		}
		activeRuns.add(runId);
		return new Started(runId,sourceId,name,source.provider().name(),trigger,retryCount,started);
	}

	/** Fetches, applies and records the outcome, then always releases the lock. */
	private void finish(Started run) {
		try {
			JobIngestionService.SyncResult result=sync(run.sourceId());
			boolean failed=result.hasFailure();
			Instant finished=Instant.now(); long duration=Math.max(0,Duration.between(run.at(),finished).toMillis());
			String status=failed?"FAILED":"COMPLETED";
			boolean retryable=failed && isTransient(result.error());
			Instant nextRetry=retryable&&run.retryCount()<maxRetries?finished.plusSeconds(backoffSeconds(run.retryCount()+1)):null;
			jdbc.update("UPDATE ingestion_runs SET status=?,completed_at=?,duration_ms=?,discovered=?,processed=?,created=?,updated=?,skipped=?,failed=?,closed=?,rate_limit_responses=?,error_summary=?,failure_details=?,next_retry_at=?,updated_at=? WHERE id=?",status,ts(finished),duration,result.discovered(),result.processed(),result.created(),result.updated(),result.skipped(),result.failed(),result.closed(),result.rateLimitResponses(),failed?result.error():null,failed?result.error():null,ts(nextRetry),ts(finished),run.runId());
			metrics.counter("lumio.ingestion.items.discovered").increment(result.discovered()); metrics.counter("lumio.ingestion.items.created").increment(result.created()); metrics.counter("lumio.ingestion.items.updated").increment(result.updated()); metrics.counter("lumio.ingestion.items.skipped").increment(result.skipped()); metrics.counter("lumio.ingestion.items.failed").increment(result.failed());
			metrics.counter("lumio.ingestion.attempts", "status",status).increment(); metrics.counter("lumio.ingestion.runs", "status",status).increment(); metrics.timer("lumio.ingestion.source.latency").record(Duration.ofMillis(duration)); metrics.summary("lumio.ingestion.run.duration").record(duration);
			if (failed) log.warn("Job source sync failed (sourceId={}, source={}, provider={}, trigger={}, failure={}, retryAt={}, durationMs={})", run.sourceId(), run.sourceName(), run.provider(), run.trigger(), result.error(), nextRetry, duration);
			else log.info("Job source sync completed (sourceId={}, source={}, provider={}, trigger={}, fetched={}, created={}, updated={}, closed={}, skipped={}, durationMs={})", run.sourceId(), run.sourceName(), run.provider(), run.trigger(), result.discovered(), result.created(), result.updated(), result.closed(), result.skipped(), duration);
			// Candidates' stored matches pick up new and changed listings; if this is missed, the daily full refresh covers it.
			if (!failed && result.created()+result.updated()>0) matchRefresh.jobsChanged();
		}
		catch (RuntimeException exception) {
			// Recording the outcome failed (for example the database went away). The lease expiry check closes the run later.
			log.error("Job source sync outcome could not be recorded (runId={}, failure={})", run.runId(), exception.getClass().getName());
		}
		finally {
			activeRuns.remove(run.runId());
			jdbc.update("DELETE FROM ingestion_source_locks WHERE source_id=? AND run_id=?",run.sourceId(),run.runId());
		}
	}

	private void abandon(Started run,String reason) {
		activeRuns.remove(run.runId());
		Instant now=Instant.now();
		jdbc.update("UPDATE ingestion_runs SET status='FAILED',completed_at=?,error_summary=?,updated_at=? WHERE id=?",ts(now),reason,ts(now),run.runId());
		jdbc.update("DELETE FROM ingestion_source_locks WHERE source_id=? AND run_id=?",run.sourceId(),run.runId());
	}

	/** A run left RUNNING by a stopped process, whose lease has lapsed, is recorded as failed. */
	private void failInterruptedRuns() {
		Instant now=Instant.now();
		int interrupted=jdbc.update("UPDATE ingestion_runs SET status='FAILED', completed_at=?, duration_ms=GREATEST(0, (extract(epoch from (? - COALESCE(started_at, created_at)))*1000)::bigint), error_summary='Execution lease expired after application interruption', updated_at=? WHERE status IN ('RUNNING','QUEUED') AND created_at < ? AND NOT EXISTS (SELECT 1 FROM ingestion_source_locks l WHERE l.run_id=ingestion_runs.id AND l.locked_until > ?)", ts(now), ts(now), ts(now), ts(now.minusSeconds(60)), ts(now));
		if (interrupted>0) log.warn("Recorded {} interrupted job source sync(s) as failed", interrupted);
	}

	/** A rolled-back sync must still finish its run record instead of leaving it RUNNING. */
	private JobIngestionService.SyncResult sync(UUID sourceId) {
		try { return ingestion.syncSource(sourceId); }
		catch (RuntimeException exception) {
			String code=exception.getClass().getSimpleName();
			log.warn("Job source sync threw (sourceId={}, failure={})", sourceId, exception.getClass().getName());
			log.debug("Job source sync failure detail", exception);
			try { ingestion.recordFailure(sourceId, code); }
			catch (RuntimeException ignored) { /* The run record below still says what happened. */ }
			return new JobIngestionService.SyncResult(0,0,0,0,0,1,0,0,true,code);
		}
	}

	/** The PostgreSQL driver cannot bind java.time.Instant directly. */
	private static Timestamp ts(Instant value) { return value==null?null:Timestamp.from(value); }
	private static ApiException conflict(String detail) { return new ApiException(409,ErrorCodes.CONFLICT,"Ingestion unavailable",detail); }
	private static ApiException notFound(String detail) { return new ApiException(404,ErrorCodes.NOT_FOUND,"Not found",detail); }

	private void registerConfiguredSources() {
		for (String item:configuredSources.split(";")) {
			String[] f=item.strip().split("\\|",4);
			if(f.length!=4 || !"true".equalsIgnoreCase(f[3].strip())) continue;
			try { JobSourceType type=JobSourceType.valueOf(f[0].strip().toUpperCase(java.util.Locale.ROOT)); if(type!=JobSourceType.USER_SUBMITTED) ingestion.registerSource(type,f[1].strip(),f[2].strip()); }
			catch(RuntimeException exception) { log.warn("LUMIO_JOB_SOURCES entry ignored ({})", exception.getClass().getSimpleName()); }
		}
	}
	private static long backoffSeconds(int attempt) { return Math.min(3600L, 30L << Math.min(10,Math.max(0,attempt-1))); }
	private static boolean isTransient(String error) {
		if(error==null) return false;
		if(error.startsWith("HTTP_")) {
			try { int status=Integer.parseInt(error.substring(5)); return status==429 || status>=500; }
			catch(NumberFormatException ignored) { return false; }
		}
		return !error.equals("IllegalArgumentException") && !error.startsWith("Invalid") && !error.startsWith("Source ");
	}

	private static java.util.concurrent.ThreadFactory workerThreads() {
		AtomicInteger number=new AtomicInteger();
		return task -> {
			Thread thread=new Thread(task,"job-sync-"+number.incrementAndGet());
			thread.setDaemon(true);
			return thread;
		};
	}
}
