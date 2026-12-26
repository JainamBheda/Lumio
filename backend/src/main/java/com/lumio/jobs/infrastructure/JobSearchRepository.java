package com.lumio.jobs.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Visibility, filtering, ordering and paging of listings in the database. */
@Repository
public class JobSearchRepository {

	/** Cities that are commonly written two ways. */
	private static final List<List<String>> PLACE_ALIASES = List.of(
			List.of("bangalore", "bengaluru"), List.of("gurgaon", "gurugram"), List.of("mumbai", "bombay"),
			List.of("chennai", "madras"), List.of("kochi", "cochin"), List.of("mysore", "mysuru"));

	public enum Sort { NEWEST, VERIFIED, TITLE }

	/** Null members do not filter. Unknown requirements are never treated as a mismatch. */
	public record Filter(UUID owner, String query, List<UUID> queryCompanies, String location, String employmentType,
			String workMode, String source, Instant postedAfter, Integer experienceMax, Integer graduationYear) { }

	private final JdbcTemplate jdbc;

	public JobSearchRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public long count(Filter filter) {
		List<Object> arguments = new ArrayList<>();
		String where = where(filter, arguments);
		Long total = jdbc.queryForObject("SELECT count(*) " + where, Long.class, arguments.toArray());
		return total == null ? 0 : total;
	}

	public List<UUID> ids(Filter filter, Sort sort, int limit, long offset) {
		List<Object> arguments = new ArrayList<>();
		String where = where(filter, arguments);
		arguments.add(limit);
		arguments.add(offset);
		return jdbc.query("SELECT j.id " + where + " ORDER BY " + order(sort) + ", j.id LIMIT ? OFFSET ?",
				(rs, n) -> rs.getObject(1, UUID.class), arguments.toArray());
	}

	/**
	 * What scoring a listing reads, without the rest of the row. {@code analysis} is null when the listing has no
	 * stored analysis from the given analyser version, and then {@code description} is always filled, so it can be
	 * analysed now; otherwise {@code description} is empty unless it was asked for.
	 */
	public record Scorable(UUID id, String title, String location, String workMode, String employmentType,
			String analysis, String description) { }

	/**
	 * A matching listing and when what scoring reads of it last changed; {@code analysedAt} is null when it has no
	 * stored analysis from the given analyser version, so a score for it can't be kept.
	 */
	public record Stamped(UUID id, Long analysedAt) { }

	/** The matching listings in the given order, without anything large. */
	public List<Stamped> stamped(Filter filter, Sort sort, int limit, String analysisVersion) {
		List<Object> arguments = new ArrayList<>(List.of(analysisVersion));
		String where = where(filter, arguments);
		arguments.add(limit);
		return jdbc.query("SELECT j.id, CASE WHEN j.requirements_version = ? AND j.analysis_hash IS NOT NULL "
				+ "THEN (extract(epoch FROM j.analyzed_at) * 1000000)::bigint END "
				+ where + " ORDER BY " + order(sort) + ", j.id LIMIT ?",
				(rs, n) -> new Stamped(rs.getObject(1, UUID.class), (Long) rs.getObject(2)), arguments.toArray());
	}

	/** What scoring reads of these listings, in no particular order. */
	public List<Scorable> scorable(Collection<UUID> ids, String analysisVersion, boolean withText) {
		if (ids.isEmpty()) return List.of();
		return jdbc.query("SELECT j.id, j.title, j.location, j.work_mode, j.employment_type, "
				+ "CASE WHEN j.requirements_version = ? THEN j.analysis::text END, "
				+ "CASE WHEN ? OR j.requirements_version IS DISTINCT FROM ? OR j.analysis IS NULL "
				+ "THEN j.description ELSE '' END FROM jobs j WHERE j.id = ANY(?::uuid[])",
				(rs, n) -> new Scorable(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
						rs.getString(5), rs.getString(6), rs.getString(7)),
				analysisVersion, withText, analysisVersion, uuidArray(ids));
	}

	/** Stored analyses from the given analyser version, by listing; listings without one are left out. */
	public Map<UUID, String> analyses(Collection<UUID> ids, String analysisVersion) {
		if (ids.isEmpty()) return Map.of();
		Map<UUID, String> found = new HashMap<>();
		jdbc.query("SELECT id, analysis::text FROM jobs WHERE id = ANY(?::uuid[]) AND requirements_version = ? "
				+ "AND analysis IS NOT NULL",
				rs -> { found.put(rs.getObject(1, UUID.class), rs.getString(2)); },
				uuidArray(ids), analysisVersion);
		return found;
	}

	/** A uuid[] literal; the values are UUIDs, so nothing needs quoting. */
	private static String uuidArray(Collection<UUID> ids) {
		return "{" + String.join(",", ids.stream().map(UUID::toString).toList()) + "}";
	}

	private static String order(Sort sort) {
		return switch (sort) {
			case NEWEST -> "coalesce(j.published_at, j.first_seen_at) DESC";
			case VERIFIED -> "j.last_verified_at DESC";
			case TITLE -> "lower(j.title)";
		};
	}

	private static String where(Filter filter, List<Object> arguments) {
		StringBuilder sql = new StringBuilder("FROM jobs j JOIN job_sources s ON s.id = j.source_id "
				+ "WHERE j.status = 'ACTIVE' AND j.deduplication_status = 'CONFIRMED' "
				+ "AND (j.expires_at IS NULL OR j.expires_at > now()) "
				+ "AND (j.owner_user_id IS NULL OR j.owner_user_id = ?)");
		arguments.add(filter.owner());
		if (filter.query() != null) {
			// One index per kind of match: joined with OR, the full-text index can't be used and every listing's
			// search document is read instead.
			sql.append(" AND j.id IN (SELECT t.id FROM jobs t WHERE t.search_vector @@ websearch_to_tsquery('english', ?) "
					+ "UNION SELECT t.id FROM jobs t WHERE t.title ILIKE ?");
			arguments.add(filter.query());
			arguments.add(contains(filter.query()));
			if (!filter.queryCompanies().isEmpty()) {
				sql.append(" UNION SELECT t.id FROM jobs t WHERE t.company_id IN (")
						.append(String.join(",", java.util.Collections.nCopies(filter.queryCompanies().size(), "?")))
						.append(')');
				arguments.addAll(filter.queryCompanies());
			}
			sql.append(')');
		}
		if (filter.location() != null) {
			List<String> places = places(filter.location());
			sql.append(" AND (")
					.append(String.join(" OR ", java.util.Collections.nCopies(places.size(), "j.location ILIKE ?")))
					.append(')');
			places.forEach(place -> arguments.add(contains(place)));
		}
		add(sql, arguments, " AND j.employment_type = ?", filter.employmentType());
		add(sql, arguments, " AND j.work_mode = ?", filter.workMode());
		add(sql, arguments, " AND s.provider = ?", filter.source());
		add(sql, arguments, " AND coalesce(j.published_at, j.first_seen_at) >= ?",
				filter.postedAfter() == null ? null : Timestamp.from(filter.postedAfter()));
		add(sql, arguments, " AND (j.min_experience_years IS NULL OR j.min_experience_years <= ?)", filter.experienceMax());
		if (filter.graduationYear() != null) {
			sql.append(" AND (j.graduation_years IS NULL OR ? = ANY(j.graduation_years) OR ? >= j.graduation_from)");
			arguments.add(filter.graduationYear());
			arguments.add(filter.graduationYear());
		}
		return sql.toString();
	}

	private static void add(StringBuilder sql, List<Object> arguments, String clause, Object value) {
		if (value == null) return;
		sql.append(clause);
		arguments.add(value);
	}

	static List<String> places(String location) {
		String lower = location.toLowerCase(Locale.ROOT);
		return PLACE_ALIASES.stream().filter(group -> group.contains(lower)).findFirst().orElse(List.of(location));
	}

	/** A LIKE pattern that matches the text literally. */
	static String contains(String value) {
		return "%" + value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
	}
}
