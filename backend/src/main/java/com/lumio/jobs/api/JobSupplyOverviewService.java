package com.lumio.jobs.api;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.jobs.domain.SourceHealthRules;

/**
 * One read-only summary of job supply for the admin dashboard: how many public
 * listings candidates can see, how fresh they are, where they come from, what
 * changed each day and which syncs failed. Private imports are never counted.
 */
@Service
public class JobSupplyOverviewService {

	/** Days are counted in India time, where the candidates are. */
	static final String ZONE = "Asia/Kolkata";
	static final int DAYS = 14;
	private static final int RECENT_FAILURES = 8;
	/** Matches what search shows: confirmed, open, public and not past its closing date. */
	private static final String VISIBLE = "j.status='ACTIVE' AND j.deduplication_status='CONFIRMED' "
			+ "AND j.owner_user_id IS NULL AND (j.expires_at IS NULL OR j.expires_at > ?)";

	private final JdbcTemplate jdbc;
	private final JobSourceOperationsService sources;

	public JobSupplyOverviewService(JdbcTemplate jdbc, JobSourceOperationsService sources) {
		this.jdbc = jdbc;
		this.sources = sources;
	}

	@Transactional(readOnly = true)
	public Overview overview() {
		Instant now = Instant.now();
		Timestamp at = Timestamp.from(now);
		Timestamp weekAgo = Timestamp.from(now.minusSeconds(7 * 86_400L));
		Timestamp dayAgo = Timestamp.from(now.minusSeconds(86_400L));
		Timestamp weekAhead = Timestamp.from(now.plusSeconds(7 * 86_400L));

		int closed = closedSince(weekAgo);
		Listings listings = jdbc.queryForObject("SELECT "
				+ "count(*) FILTER (WHERE " + VISIBLE + "), "
				+ "count(*) FILTER (WHERE j.status='ACTIVE' AND j.deduplication_status='NEEDS_REVIEW' AND j.owner_user_id IS NULL), "
				+ "count(*) FILTER (WHERE " + VISIBLE + " AND j.first_seen_at > ?), "
				+ "count(*) FILTER (WHERE " + VISIBLE + " AND j.expires_at <= ?) "
				+ "FROM jobs j",
				(rs, n) -> new Listings(rs.getInt(1), rs.getInt(2), rs.getInt(3), closed, rs.getInt(4)),
				at, at, weekAgo, at, weekAhead);

		Freshness freshness = jdbc.queryForObject("SELECT "
				+ "count(*) FILTER (WHERE j.last_verified_at > ?), "
				+ "count(*) FILTER (WHERE j.last_verified_at <= ? AND j.last_verified_at > ?), "
				+ "count(*) FILTER (WHERE j.last_verified_at <= ?) "
				+ "FROM jobs j WHERE " + VISIBLE,
				(rs, n) -> new Freshness(rs.getInt(1), rs.getInt(2), rs.getInt(3)),
				dayAgo, dayAgo, weekAgo, weekAgo, at);

		List<ProviderCount> providers = jdbc.query("SELECT s.provider, count(DISTINCT s.id), "
				+ "count(DISTINCT r.job_id) FILTER (WHERE r.status='ACTIVE' AND " + VISIBLE + ") "
				+ "FROM job_sources s LEFT JOIN job_source_references r ON r.source_id=s.id "
				+ "LEFT JOIN jobs j ON j.id=r.job_id WHERE s.provider <> 'USER_SUBMITTED' "
				+ "GROUP BY s.provider ORDER BY 3 DESC, 1",
				(rs, n) -> new ProviderCount(rs.getString(1), rs.getInt(2), rs.getInt(3)), at);

		Map<String, Integer> health = new LinkedHashMap<>();
		for (SourceHealthRules.Health state : SourceHealthRules.Health.values()) health.put(state.name(), 0);
		sources.list().forEach(source -> health.merge(source.health(), 1, Integer::sum));

		List<Failure> failures = jdbc.query("SELECT id, source_id, source_name, error_summary, "
				+ "coalesce(completed_at, updated_at) FROM ingestion_runs WHERE status='FAILED' "
				+ "ORDER BY coalesce(completed_at, updated_at) DESC LIMIT " + RECENT_FAILURES,
				(rs, n) -> new Failure(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getString(4), rs.getTimestamp(5).toInstant()));

		return new Overview(now, listings, freshness, providers, health, days(at), failures);
	}

	private int closedSince(Timestamp since) {
		Integer closed = jdbc.queryForObject("SELECT count(DISTINCT h.job_id) FROM job_status_history h "
				+ "JOIN jobs j ON j.id=h.job_id WHERE h.status='CLOSED' AND h.changed_at > ? AND j.owner_user_id IS NULL",
				Integer.class, since);
		return closed == null ? 0 : closed;
	}

	/** The last {@link #DAYS} days, oldest first, with zeros for quiet days. */
	private List<Day> days(Timestamp now) {
		return jdbc.query("""
				WITH d AS (
				  SELECT generate_series((?::timestamptz AT TIME ZONE '%1$s')::date - %2$d,
				                         (?::timestamptz AT TIME ZONE '%1$s')::date, interval '1 day')::date AS day),
				added AS (
				  SELECT (first_seen_at AT TIME ZONE '%1$s')::date AS day, count(*) AS n FROM jobs
				  WHERE owner_user_id IS NULL AND first_seen_at > ?::timestamptz - interval '%3$d days' GROUP BY 1),
				closed AS (
				  SELECT (h.changed_at AT TIME ZONE '%1$s')::date AS day, count(DISTINCT h.job_id) AS n
				  FROM job_status_history h JOIN jobs j ON j.id = h.job_id
				  WHERE h.status = 'CLOSED' AND j.owner_user_id IS NULL
				    AND h.changed_at > ?::timestamptz - interval '%3$d days' GROUP BY 1),
				ran AS (
				  SELECT (created_at AT TIME ZONE '%1$s')::date AS day,
				         count(*) FILTER (WHERE status IN ('COMPLETED','PARTIAL_SUCCESS')) AS ok,
				         count(*) FILTER (WHERE status = 'FAILED') AS failed
				  FROM ingestion_runs WHERE created_at > ?::timestamptz - interval '%3$d days' GROUP BY 1)
				SELECT d.day, coalesce(added.n, 0), coalesce(closed.n, 0), coalesce(ran.ok, 0), coalesce(ran.failed, 0)
				FROM d LEFT JOIN added USING (day) LEFT JOIN closed USING (day) LEFT JOIN ran USING (day)
				ORDER BY d.day""".formatted(ZONE, DAYS - 1, DAYS + 1),
				(rs, n) -> new Day(((Date) rs.getObject(1, Date.class)).toLocalDate(), rs.getInt(2), rs.getInt(3),
						rs.getInt(4), rs.getInt(5)),
				now, now, now, now, now);
	}

	/**
	 * @param visible what candidates can find now
	 * @param awaitingReview possible duplicates hidden until an operator decides
	 */
	public record Listings(int visible, int awaitingReview, int addedLast7Days, int closedLast7Days, int expiringNext7Days) { }

	/** Visible listings by when their source last confirmed them. Over a week shows as "Status unconfirmed". */
	public record Freshness(int checkedLastDay, int checkedLastWeek, int unconfirmed) { }

	public record ProviderCount(String provider, int sources, int visibleListings) { }

	public record Day(LocalDate date, int added, int closed, int runsSucceeded, int runsFailed) { }

	public record Failure(UUID runId, UUID sourceId, String sourceName, String errorSummary, Instant at) { }

	public record Overview(Instant generatedAt, Listings listings, Freshness freshness, List<ProviderCount> providers,
			Map<String, Integer> sourceHealth, List<Day> days, List<Failure> recentFailures) { }
}
