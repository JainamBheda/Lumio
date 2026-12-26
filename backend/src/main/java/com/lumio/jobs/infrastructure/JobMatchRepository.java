package com.lumio.jobs.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Repository;

/** Stored matches, the Saved and Hidden lists, and what each candidate's matches were computed from. */
@Repository
public class JobMatchRepository {

	/** Listings a candidate may see in Matches: open, confirmed, unexpired, public or their own import. */
	private static final String VISIBLE = "j.status = 'ACTIVE' AND j.deduplication_status = 'CONFIRMED' "
			+ "AND (j.expires_at IS NULL OR j.expires_at > now()) AND (j.owner_user_id IS NULL OR j.owner_user_id = ?)";
	private static final String CARD_COLUMNS = "j.id, j.title, j.company_id, j.location, j.work_mode, j.employment_type, "
			+ "j.seniority, coalesce(j.published_at, j.first_seen_at) AS posted, j.status, j.source_id, j.apply_url, "
			+ "j.source_url, j.last_verified_at";

	private static final String SAVED = "EXISTS (SELECT 1 FROM saved_jobs s WHERE s.user_id = m.user_id AND s.job_id = j.id)";

	private final JdbcTemplate jdbc;

	public JobMatchRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public record State(String profileHash, String scoreVersion, Instant computedAt, Instant refreshedAt) { }

	/** A listing to score: its stored analysis and, when the candidate has skills outside the catalog, its text. */
	public record Scorable(UUID id, String title, String location, String workMode, String employmentType,
			String analysis, String description) { }

	public record Row(UUID jobId, int score, String label, String eligibility, String summary, String scoreVersion) { }

	/** The {@link Filter#level()} that keeps {@link #FRESHER_FRIENDLY} listings. */
	public static final String FRESHER = "FRESHER";

	/**
	 * Listings pitched at students and freshers: not a mid or senior role, and asking for at most a year. What a
	 * listing doesn't say never counts against it, and one the candidate added privately always stays.
	 */
	public static final String FRESHER_FRIENDLY = "(j.owner_user_id IS NOT NULL OR ((j.seniority IS NULL OR "
			+ "j.seniority NOT IN ('MID', 'SENIOR')) AND (j.min_experience_years IS NULL OR j.min_experience_years <= 1)))";

	/**
	 * Null members do not filter; {@code withEmail} keeps only listings whose employer has an address to write to.
	 * {@code level} is a job level or {@link #FRESHER}.
	 */
	public record Filter(String role, String roleFamily, String location, String workMode, Instant postedAfter,
			String level, boolean withEmail) {

		public static final Filter NONE = new Filter(null, null, null, null, null, null, false);

		public Filter withLevel(String other) {
			return new Filter(role, roleFamily, location, workMode, postedAfter, other, withEmail);
		}
	}

	/**
	 * Whether the listing's employer has an address the contact search would use and this reader may see. The
	 * contacts module owns the rule, through the {@code company_contact_presence} view.
	 */
	private static final String HAS_CONTACT = "EXISTS (SELECT 1 FROM company_contact_presence p WHERE p.company_id = "
			+ "j.company_id AND (p.owner_user_id IS NULL OR p.owner_user_id = ?))";

	/** The same rule for one employer. */
	public boolean hasContact(UUID company, UUID user) {
		return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM company_contact_presence p "
				+ "WHERE p.company_id = ? AND (p.owner_user_id IS NULL OR p.owner_user_id = ?))", Boolean.class, company, user));
	}

	/** The rest of {@link Listed} for a stored match; takes the user once, for {@link #HAS_CONTACT}. */
	private static final String MATCH_COLUMNS = ", m.score, m.label, m.eligibility, m.summary::text, NULL, '', " + SAVED
			+ ", NULL, " + HAS_CONTACT + ", " + FRESHER_FRIENDLY + " ";

	public enum Tab { MATCHES, SAVED, HIDDEN }

	public enum Order { BEST, RECENT }

	/** The last row of the previous page: {@code score} for BEST, {@code at} for RECENT and the Saved and Hidden lists. */
	public record Cursor(Integer score, Instant at, UUID id) { }

	public record Listed(UUID id, String title, UUID companyId, String location, String workMode, String employmentType,
			String level, Instant postedAt, String status, UUID sourceId, String applyUrl, String sourceUrl,
			Instant lastVerifiedAt, Integer score, String label, String eligibility, String summary, String analysis,
			String description, boolean saved, Instant listedAt, boolean hasContact, boolean fresherFriendly) { }

	/** Holds the candidate's refresh lock until the transaction ends, so refreshes of one candidate never overlap. */
	public void lock(UUID user) {
		jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", (ResultSetExtractor<Object>) rs -> null,
				"job_matches:" + user);
	}

	public Instant databaseNow() {
		return jdbc.queryForObject("SELECT clock_timestamp()", Timestamp.class).toInstant();
	}

	public State state(UUID user) {
		List<State> found = jdbc.query("SELECT profile_hash, score_version, computed_at, refreshed_at FROM job_match_state "
				+ "WHERE user_id = ?", (rs, n) -> new State(rs.getString(1), rs.getString(2), instant(rs, 3), instant(rs, 4)), user);
		return found.isEmpty() ? null : found.get(0);
	}

	public void saveState(UUID user, String profileHash, String scoreVersion, Instant computedAt, Instant refreshedAt) {
		jdbc.update("INSERT INTO job_match_state(user_id, profile_hash, score_version, computed_at, refreshed_at) "
						+ "VALUES (?,?,?,?,?) ON CONFLICT (user_id) DO UPDATE SET profile_hash = excluded.profile_hash, "
						+ "score_version = excluded.score_version, computed_at = excluded.computed_at, refreshed_at = excluded.refreshed_at",
				user, profileHash, scoreVersion, Timestamp.from(computedAt), Timestamp.from(refreshedAt));
	}

	/** Recorded at most once an hour, so reading the list rarely writes. */
	public void touchViewed(UUID user) {
		jdbc.update("UPDATE job_match_state SET viewed_at = now() WHERE user_id = ? AND viewed_at < now() - interval '1 hour'",
				user);
	}

	public List<UUID> activeUsers(int days) {
		return jdbc.query("SELECT user_id FROM job_match_state WHERE viewed_at > now() - make_interval(days => ?)",
				(rs, n) -> rs.getObject(1, UUID.class), days);
	}

	public boolean hasAnalysesAfter(UUID user, Instant since) {
		return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM jobs j WHERE j.analyzed_at > ? AND "
				+ VISIBLE + ")", Boolean.class, Timestamp.from(since), user));
	}

	/** Every listing visible to the candidate, or only those analysed after {@code since}. */
	public List<Scorable> scorable(UUID user, Instant since, boolean withText) {
		String text = withText ? "j.description" : "''";
		List<Object> arguments = new ArrayList<>();
		String sql = "SELECT j.id, j.title, j.location, j.work_mode, j.employment_type, j.analysis::text, " + text
				+ " FROM jobs j WHERE j.analysis IS NOT NULL AND " + VISIBLE;
		arguments.add(user);
		if (since != null) {
			sql += " AND j.analyzed_at > ?";
			arguments.add(Timestamp.from(since));
		}
		return jdbc.query(sql, (rs, n) -> new Scorable(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
				rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7)), arguments.toArray());
	}

	public void replaceAll(UUID user, List<Row> rows, Instant at) {
		jdbc.update("DELETE FROM job_matches WHERE user_id = ?", user);
		upsert(user, rows, at);
	}

	public void upsert(UUID user, List<Row> rows, Instant at) {
		Timestamp computed = Timestamp.from(at);
		jdbc.batchUpdate("INSERT INTO job_matches(user_id, job_id, score, label, eligibility, summary, score_version, computed_at) "
				+ "VALUES (?,?,?,?,?,?::jsonb,?,?) ON CONFLICT (user_id, job_id) DO UPDATE SET score = excluded.score, "
				+ "label = excluded.label, eligibility = excluded.eligibility, summary = excluded.summary, "
				+ "score_version = excluded.score_version, computed_at = excluded.computed_at",
				rows, 500, (statement, row) -> {
					statement.setObject(1, user);
					statement.setObject(2, row.jobId());
					statement.setInt(3, row.score());
					statement.setString(4, row.label());
					statement.setString(5, row.eligibility());
					statement.setString(6, row.summary());
					statement.setString(7, row.scoreVersion());
					statement.setTimestamp(8, computed);
				});
	}

	public void remove(UUID user, Collection<UUID> jobIds) {
		if (jobIds.isEmpty()) return;
		List<Object> arguments = new ArrayList<>();
		arguments.add(user);
		arguments.addAll(jobIds);
		jdbc.update("DELETE FROM job_matches WHERE user_id = ? AND job_id IN (" + placeholders(jobIds.size()) + ")",
				arguments.toArray());
	}

	/** Drops matches for listings that closed or expired, then all but the best {@code keep}. */
	public void prune(UUID user, int keep) {
		jdbc.update("DELETE FROM job_matches m USING jobs j WHERE m.user_id = ? AND j.id = m.job_id AND NOT ("
				+ VISIBLE + ")", user, user);
		jdbc.update("DELETE FROM job_matches WHERE user_id = ? AND job_id IN (SELECT job_id FROM job_matches "
				+ "WHERE user_id = ? ORDER BY score DESC, job_id OFFSET ?)", user, user, keep);
	}

	public List<Listed> list(UUID user, Tab tab, Filter filter, Order order, Cursor after, int limit, boolean withText) {
		List<Object> arguments = new ArrayList<>();
		StringBuilder sql = new StringBuilder("SELECT ").append(CARD_COLUMNS);
		String text = withText ? "j.description" : "''";
		switch (tab) {
			case MATCHES -> {
				sql.append(MATCH_COLUMNS);
				arguments.add(user);
				sql.append(matchesFrom(user, arguments));
			}
			case SAVED, HIDDEN -> {
				sql.append(", NULL, NULL, NULL, NULL, j.analysis::text, ").append(text).append(", ")
						.append(tab == Tab.SAVED ? "true" : "false").append(", l.created_at, ").append(HAS_CONTACT)
						.append(", ").append(FRESHER_FRIENDLY).append(' ');
				arguments.add(user);
				sql.append(listFrom(user, tab, arguments));
			}
		}
		where(sql, arguments, filter, user);
		if (tab == Tab.MATCHES && order == Order.BEST) {
			if (after != null) {
				sql.append(" AND (m.score < ? OR (m.score = ? AND j.id > ?))");
				Collections.addAll(arguments, after.score(), after.score(), after.id());
			}
			sql.append(" ORDER BY m.score DESC, j.id ASC");
		}
		else if (tab == Tab.MATCHES) {
			if (after != null) {
				sql.append(" AND (coalesce(j.published_at, j.first_seen_at) < ? OR "
						+ "(coalesce(j.published_at, j.first_seen_at) = ? AND j.id < ?))");
				Collections.addAll(arguments, Timestamp.from(after.at()), Timestamp.from(after.at()), after.id());
			}
			sql.append(" ORDER BY coalesce(j.published_at, j.first_seen_at) DESC, j.id DESC");
		}
		else {
			if (after != null) {
				sql.append(" AND (l.created_at < ? OR (l.created_at = ? AND j.id < ?))");
				Collections.addAll(arguments, Timestamp.from(after.at()), Timestamp.from(after.at()), after.id());
			}
			sql.append(" ORDER BY l.created_at DESC, j.id DESC");
		}
		sql.append(" LIMIT ?");
		arguments.add(limit);
		return jdbc.query(sql.toString(), JobMatchRepository::listed, arguments.toArray());
	}

	/**
	 * Strong and Good matches Lumio first saw after {@code seenAfter}, best first, without listings the candidate
	 * saved, hid or added themselves.
	 */
	public List<Listed> newMatches(UUID user, Filter filter, Instant seenAfter, int limit) {
		List<Object> arguments = new ArrayList<>();
		arguments.add(user);
		StringBuilder sql = new StringBuilder("SELECT ").append(CARD_COLUMNS).append(MATCH_COLUMNS)
				.append(matchesFrom(user, arguments)).append(" AND m.label IN ('STRONG', 'GOOD') AND j.owner_user_id IS NULL "
						+ "AND j.first_seen_at > ? AND NOT ").append(SAVED);
		arguments.add(Timestamp.from(seenAfter));
		where(sql, arguments, filter, user);
		sql.append(" ORDER BY m.score DESC, j.id ASC LIMIT ?");
		arguments.add(limit);
		return jdbc.query(sql.toString(), JobMatchRepository::listed, arguments.toArray());
	}

	private static Listed listed(ResultSet rs, int row) throws SQLException {
		return new Listed(rs.getObject(1, UUID.class), rs.getString(2),
				rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
				instant(rs, 8), rs.getString(9), rs.getObject(10, UUID.class), rs.getString(11), rs.getString(12),
				instant(rs, 13), (Integer) rs.getObject(14), rs.getString(15), rs.getString(16), rs.getString(17),
				rs.getString(18), rs.getString(19), rs.getBoolean(20), instant(rs, 21), rs.getBoolean(22),
				rs.getBoolean(23));
	}

	public long count(UUID user, Tab tab, Filter filter) {
		List<Object> arguments = new ArrayList<>();
		StringBuilder sql = new StringBuilder("SELECT count(*) ");
		sql.append(tab == Tab.MATCHES ? matchesFrom(user, arguments) : listFrom(user, tab, arguments));
		where(sql, arguments, filter, user);
		Long count = jdbc.queryForObject(sql.toString(), Long.class, arguments.toArray());
		return count == null ? 0 : count;
	}

	/** {@code everyLevel} ignores the filter's level; the two are the same without one. */
	public record MatchCount(long shown, long everyLevel) { }

	/** Counts the Matches tab with and without the filter's level in one read. */
	public MatchCount countMatches(UUID user, Filter filter) {
		if (!FRESHER.equals(filter.level())) {
			long shown = count(user, Tab.MATCHES, filter);
			return new MatchCount(shown, shown);
		}
		List<Object> arguments = new ArrayList<>();
		StringBuilder sql = new StringBuilder("SELECT count(*) FILTER (WHERE ").append(FRESHER_FRIENDLY)
				.append("), count(*) ").append(matchesFrom(user, arguments));
		where(sql, arguments, filter.withLevel(null), user);
		return jdbc.queryForObject(sql.toString(), (rs, n) -> new MatchCount(rs.getLong(1), rs.getLong(2)),
				arguments.toArray());
	}

	public boolean hide(UUID user, UUID jobId) {
		jdbc.update("DELETE FROM saved_jobs WHERE user_id = ? AND job_id = ?", user, jobId);
		return jdbc.update("INSERT INTO hidden_jobs(user_id, job_id) VALUES (?,?) ON CONFLICT DO NOTHING", user, jobId) == 1;
	}

	public void unhide(UUID user, UUID jobId) {
		jdbc.update("DELETE FROM hidden_jobs WHERE user_id = ? AND job_id = ?", user, jobId);
	}

	/** Saves the listings the candidate may see and that are still open; returns how many were newly saved. */
	public int saveAll(UUID user, Collection<UUID> jobIds) {
		if (jobIds.isEmpty()) return 0;
		String in = placeholders(jobIds.size());
		List<Object> arguments = new ArrayList<>();
		arguments.add(user);
		arguments.addAll(jobIds);
		jdbc.update("DELETE FROM hidden_jobs WHERE user_id = ? AND job_id IN (" + in + ")", arguments.toArray());
		arguments.add(user);
		return jdbc.update("INSERT INTO saved_jobs(user_id, job_id) SELECT ?, j.id FROM jobs j WHERE j.id IN (" + in
				+ ") AND " + VISIBLE + " ON CONFLICT DO NOTHING", arguments.toArray());
	}

	private static String placeholders(int count) {
		return String.join(",", Collections.nCopies(count, "?"));
	}

	public boolean visible(UUID user, UUID jobId) {
		return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM jobs j WHERE j.id = ? AND "
				+ "(j.owner_user_id IS NULL OR j.owner_user_id = ?))", Boolean.class, jobId, user));
	}

	private static String matchesFrom(UUID user, List<Object> arguments) {
		arguments.add(user);
		arguments.add(user);
		return "FROM job_matches m JOIN jobs j ON j.id = m.job_id WHERE m.user_id = ? AND " + VISIBLE
				+ " AND NOT EXISTS (SELECT 1 FROM hidden_jobs h WHERE h.user_id = m.user_id AND h.job_id = j.id)";
	}

	/** Saved and hidden listings stay listed after they close, so they never disappear without explanation. */
	private static String listFrom(UUID user, Tab tab, List<Object> arguments) {
		arguments.add(user);
		arguments.add(user);
		return "FROM " + (tab == Tab.SAVED ? "saved_jobs" : "hidden_jobs") + " l JOIN jobs j ON j.id = l.job_id "
				+ "WHERE l.user_id = ? AND (j.owner_user_id IS NULL OR j.owner_user_id = ?)";
	}

	private static void where(StringBuilder sql, List<Object> arguments, Filter filter, UUID user) {
		if (filter.withEmail()) {
			sql.append(" AND ").append(HAS_CONTACT);
			arguments.add(user);
		}
		if (filter.role() != null) {
			sql.append(" AND (j.title ILIKE ?");
			arguments.add(JobSearchRepository.contains(filter.role()));
			if (filter.roleFamily() != null) {
				sql.append(" OR j.role_family = ?");
				arguments.add(filter.roleFamily());
			}
			sql.append(')');
		}
		if (filter.location() != null) {
			List<String> places = JobSearchRepository.places(filter.location());
			sql.append(" AND (").append(String.join(" OR ", Collections.nCopies(places.size(), "j.location ILIKE ?")))
					.append(')');
			places.forEach(place -> arguments.add(JobSearchRepository.contains(place)));
		}
		if (filter.workMode() != null) {
			sql.append(" AND j.work_mode = ?");
			arguments.add(filter.workMode());
		}
		if (filter.postedAfter() != null) {
			sql.append(" AND coalesce(j.published_at, j.first_seen_at) >= ?");
			arguments.add(Timestamp.from(filter.postedAfter()));
		}
		if (FRESHER.equals(filter.level())) {
			sql.append(" AND ").append(FRESHER_FRIENDLY);
		}
		else if (filter.level() != null) {
			sql.append(" AND j.seniority = ?");
			arguments.add(filter.level());
		}
	}

	private static Instant instant(ResultSet rs, int column) throws SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}
}
