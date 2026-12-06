package com.lumio.jobs.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
		String order = switch (sort) {
			case NEWEST -> "coalesce(j.published_at, j.first_seen_at) DESC";
			case VERIFIED -> "j.last_verified_at DESC";
			case TITLE -> "lower(j.title)";
		};
		arguments.add(limit);
		arguments.add(offset);
		return jdbc.query("SELECT j.id " + where + " ORDER BY " + order + ", j.id LIMIT ? OFFSET ?",
				(rs, n) -> rs.getObject(1, UUID.class), arguments.toArray());
	}

	private static String where(Filter filter, List<Object> arguments) {
		StringBuilder sql = new StringBuilder("FROM jobs j JOIN job_sources s ON s.id = j.source_id "
				+ "WHERE j.status = 'ACTIVE' AND j.deduplication_status = 'CONFIRMED' "
				+ "AND (j.expires_at IS NULL OR j.expires_at > now()) "
				+ "AND (j.owner_user_id IS NULL OR j.owner_user_id = ?)");
		arguments.add(filter.owner());
		if (filter.query() != null) {
			sql.append(" AND (j.search_vector @@ websearch_to_tsquery('english', ?) OR j.title ILIKE ?");
			arguments.add(filter.query());
			arguments.add(contains(filter.query()));
			if (!filter.queryCompanies().isEmpty()) {
				sql.append(" OR j.company_id IN (")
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

	private static List<String> places(String location) {
		String lower = location.toLowerCase(Locale.ROOT);
		return PLACE_ALIASES.stream().filter(group -> group.contains(lower)).findFirst().orElse(List.of(location));
	}

	/** A LIKE pattern that matches the text literally. */
	private static String contains(String value) {
		return "%" + value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
	}
}
