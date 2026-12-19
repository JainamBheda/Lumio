package com.lumio.outreach.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

/** Counts for the admin operations panel. Only codes and counts leave here, never an address or a draft. */
@Repository
public class OutreachOperationsStore {

	public record CodeCount(String code, long count) { }

	/** Time from request to ready, in milliseconds, for drafts Lumio finished on its own. */
	public record Timing(long drafts, long p50Ms, long p95Ms) { }

	private final JdbcTemplate jdbc;

	public OutreachOperationsStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** Application emails requested since the time, by their current status. Follow-ups are written at once, so not counted. */
	public Map<String, Long> draftsByStatus(Instant since) {
		return counts("SELECT status, count(*) FROM outreach_drafts WHERE style IS NOT NULL AND follow_up_to IS NULL AND created_at >= ? "
				+ "GROUP BY status ORDER BY status", since);
	}

	/** Styled drafts that became ready since the time, by how they were written (AI or TEMPLATE). */
	public Map<String, Long> readyByGenerator(Instant since) {
		return counts("SELECT generator, count(*) FROM outreach_drafts WHERE style IS NOT NULL AND follow_up_to IS NULL AND ready_at >= ? "
				+ "GROUP BY generator ORDER BY generator", since);
	}

	/**
	 * Request-to-ready times. Drafts that waited for the candidate to add an address are left out, since that time is
	 * theirs, not Lumio's.
	 */
	public Timing readyTiming(Instant since) {
		return jdbc.queryForObject("""
				SELECT count(*),
				       coalesce(percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM ready_at - created_at)), 0),
				       coalesce(percentile_cont(0.95) WITHIN GROUP (ORDER BY extract(epoch FROM ready_at - created_at)), 0)
				FROM outreach_drafts
				WHERE style IS NOT NULL AND follow_up_to IS NULL AND ready_at >= ? AND ready_at >= created_at
				  AND recipient_source IS DISTINCT FROM 'CANDIDATE'
				""", (rs, n) -> new Timing(rs.getLong(1), Math.round(rs.getDouble(2) * 1000), Math.round(rs.getDouble(3) * 1000)),
				Timestamp.from(since));
	}

	/** Why drafts requested since the time stopped short, most common first. */
	public List<CodeCount> draftProblems(Instant since) {
		return codes("SELECT error_code, count(*) FROM outreach_drafts WHERE style IS NOT NULL AND created_at >= ? "
				+ "AND error_code IS NOT NULL GROUP BY error_code ORDER BY count(*) DESC, error_code LIMIT 20", since);
	}

	/** Sends queued since the time, by status. */
	public Map<String, Long> sendsByStatus(Instant since) {
		return counts("SELECT status, count(*) FROM email_sends WHERE queued_at >= ? GROUP BY status ORDER BY status", since);
	}

	/** The last error on sends queued since the time, most common first. A send that later went out has none. */
	public List<CodeCount> sendErrors(Instant since) {
		return codes("SELECT error_code, count(*) FROM email_sends WHERE queued_at >= ? AND error_code IS NOT NULL "
				+ "GROUP BY error_code ORDER BY count(*) DESC, error_code LIMIT 20", since);
	}

	/** Candidates' send queues paused right now, by reason. */
	public List<CodeCount> pausedQueues() {
		return jdbc.query("SELECT pause_code, count(*) FROM email_send_queues WHERE paused_at IS NOT NULL "
				+ "GROUP BY pause_code ORDER BY count(*) DESC, pause_code", (rs, n) -> new CodeCount(rs.getString(1), rs.getLong(2)));
	}

	private Map<String, Long> counts(String sql, Instant since) {
		Map<String, Long> counts = new LinkedHashMap<>();
		jdbc.query(sql, (RowCallbackHandler) rs -> counts.put(rs.getString(1), rs.getLong(2)), Timestamp.from(since));
		return counts;
	}

	private List<CodeCount> codes(String sql, Instant since) {
		return jdbc.query(sql, (rs, n) -> new CodeCount(rs.getString(1), rs.getLong(2)), Timestamp.from(since));
	}
}
