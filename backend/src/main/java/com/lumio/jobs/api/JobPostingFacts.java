package com.lumio.jobs.api;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.jobs.infrastructure.JobMatchRepository;
import com.lumio.profile.api.MatchProfileService;

/**
 * What contact discovery may read about a listing and its employer. Listings a candidate added privately are
 * marked with their owner; their links are never offered as evidence about the employer, because Lumio promised
 * not to fetch them.
 */
@Service
public class JobPostingFacts {

	private final JdbcTemplate jdbc;
	private final MatchProfileService profiles;

	public JobPostingFacts(JdbcTemplate jdbc, MatchProfileService profiles) {
		this.jdbc = jdbc;
		this.profiles = profiles;
	}

	/** {@code ownerUserId} is set for a privately added listing. */
	public record Posting(UUID jobId, UUID companyId, String company, UUID ownerUserId, String title, String description,
			String applyUrl, String sourceUrl, String status) {

		public boolean privateListing() {
			return ownerUserId != null;
		}
	}

	/** A public listing, for the admin contact finder. */
	public record Brief(UUID jobId, String title, String company, UUID companyId, String location, String status) { }

	@Transactional(readOnly = true)
	public Optional<Posting> posting(UUID jobId) {
		return jdbc.query("""
				SELECT j.id, j.company_id, c.name, j.owner_user_id, j.title, j.description, j.apply_url, j.source_url, j.status
				FROM jobs j JOIN companies c ON c.id = j.company_id WHERE j.id = ?
				""", (rs, n) -> new Posting(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
				rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8),
				rs.getString(9)), jobId).stream().findFirst();
	}

	/**
	 * The skills a listing asks for, as its stored analysis read them: required first, then preferred. Empty when the
	 * listing hasn't been analysed yet.
	 */
	@Transactional(readOnly = true)
	public List<String> skillsAsked(UUID jobId) {
		return jdbc.queryForList("""
				SELECT s.item ->> 'value' FROM jobs j, LATERAL (
				    SELECT e.item, 1 AS rank, e.n FROM jsonb_array_elements(CASE WHEN jsonb_typeof(j.analysis -> 'requiredSkills')
				        = 'array' THEN j.analysis -> 'requiredSkills' ELSE '[]'::jsonb END) WITH ORDINALITY AS e(item, n)
				    UNION ALL
				    SELECT e.item, 2 AS rank, e.n FROM jsonb_array_elements(CASE WHEN jsonb_typeof(j.analysis -> 'preferredSkills')
				        = 'array' THEN j.analysis -> 'preferredSkills' ELSE '[]'::jsonb END) WITH ORDINALITY AS e(item, n)) s
				WHERE j.id = ? AND jsonb_typeof(s.item) = 'object' ORDER BY s.rank, s.n
				""", String.class, jobId).stream().filter(value -> value != null && !value.isBlank()).distinct().toList();
	}

	/** What the listing says the work involves: its responsibility lines as written, the ones under such a heading first. */
	@Transactional(readOnly = true)
	public List<String> duties(UUID jobId) {
		return jdbc.queryForList("""
				SELECT e.item ->> 'value' FROM jobs j, LATERAL jsonb_array_elements(
				    CASE WHEN jsonb_typeof(j.analysis -> 'responsibilities') = 'array' THEN j.analysis -> 'responsibilities'
				        ELSE '[]'::jsonb END) WITH ORDINALITY AS e(item, n)
				WHERE j.id = ? AND jsonb_typeof(e.item) = 'object' ORDER BY (e.item ->> 'confidence') DESC NULLS LAST, e.n
				""", String.class, jobId).stream().filter(value -> value != null && !value.isBlank()).distinct().toList();
	}

	/** Careers page addresses of the employer's own job sources (not candidates' private ones). */
	@Transactional(readOnly = true)
	public List<String> careersPages(UUID companyId) {
		return jdbc.queryForList("""
				SELECT coalesce(careers_url, CASE WHEN provider = 'CAREERS_PAGE' THEN board_id END)
				FROM job_sources WHERE company_id = ? AND owner_user_id IS NULL
				  AND coalesce(careers_url, CASE WHEN provider = 'CAREERS_PAGE' THEN board_id END) IS NOT NULL
				ORDER BY created_at LIMIT 10
				""", String.class, companyId);
	}

	/** Apply and listing links of the employer's public listings, newest first. */
	@Transactional(readOnly = true)
	public List<String> publicLinks(UUID companyId) {
		return jdbc.query("""
				SELECT apply_url, source_url FROM jobs WHERE company_id = ? AND owner_user_id IS NULL
				ORDER BY last_verified_at DESC LIMIT 50
				""", (rs, n) -> List.of(rs.getString(1), rs.getString(2)), companyId).stream()
				.flatMap(List::stream).toList();
	}

	/** Web addresses the employer's open public listings mention in their text, each as often as listings give it. */
	@Transactional(readOnly = true)
	public List<String> linksInText(UUID companyId) {
		return jdbc.query("""
				SELECT DISTINCT j.id, 'https://' || lower(m[1]) FROM (
				    SELECT id, description FROM jobs WHERE company_id = ? AND owner_user_id IS NULL AND status = 'ACTIVE'
				    ORDER BY last_verified_at DESC LIMIT 50) j,
				  LATERAL regexp_matches(j.description, '(?:https?://|\\mwww\\.)([a-z0-9][a-z0-9.-]{0,200}\\.[a-z]{2,24})(?![a-z0-9@-])', 'gi') m
				""", (rs, n) -> rs.getString(2), companyId);
	}

	/** An employer whose contact hasn't been looked for, and the listing to start from. */
	public record Unsearched(UUID companyId, UUID jobId) { }

	/**
	 * Of the employers with open public listings, those not in {@code done}, each with the listing most likely to give
	 * an address: one whose text holds an "@", then the newest. Employers with the most open listings come first.
	 */
	@Transactional(readOnly = true)
	public List<Unsearched> employersExcept(Collection<UUID> done, int limit) {
		if (limit <= 0) return List.of();
		return jdbc.query("""
				SELECT e.company_id, (SELECT j.id FROM jobs j WHERE j.company_id = e.company_id AND j.status = 'ACTIVE'
				    AND j.owner_user_id IS NULL AND j.deduplication_status = 'CONFIRMED'
				    ORDER BY (position('@' IN j.description) > 0) DESC, coalesce(j.published_at, j.first_seen_at) DESC, j.id LIMIT 1)
				FROM (SELECT company_id, count(*) AS listings FROM jobs WHERE status = 'ACTIVE' AND owner_user_id IS NULL
				        AND deduplication_status = 'CONFIRMED' AND NOT (company_id = ANY (?)) GROUP BY company_id
				      ORDER BY listings DESC, company_id LIMIT ?) e
				ORDER BY e.listings DESC, e.company_id
				""", (rs, n) -> new Unsearched(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)),
				done.toArray(UUID[]::new), limit);
	}

	/** A listing among a candidate's best matches and its employer. */
	public record Match(UUID jobId, UUID companyId) { }

	/**
	 * The candidate's best stored matches that are still open and not hidden, best first, for the contact search run
	 * ahead of time. For a student or fresher the fresher-friendly ones, which Matches shows them, come before the rest.
	 */
	@Transactional(readOnly = true)
	public List<Match> topMatches(UUID user, int limit) {
		if (limit <= 0) return List.of();
		boolean fresher = profiles.candidateFacts(user).fresher();
		return jdbc.query("""
				SELECT j.id, j.company_id FROM job_matches m JOIN jobs j ON j.id = m.job_id
				WHERE m.user_id = ? AND j.status = 'ACTIVE' AND j.deduplication_status = 'CONFIRMED'
				  AND (j.expires_at IS NULL OR j.expires_at > now()) AND (j.owner_user_id IS NULL OR j.owner_user_id = m.user_id)
				  AND NOT EXISTS (SELECT 1 FROM hidden_jobs h WHERE h.user_id = m.user_id AND h.job_id = j.id)
				ORDER BY (NOT ?::boolean OR %s) DESC, m.score DESC, j.id LIMIT ?
				""".formatted(JobMatchRepository.FRESHER_FRIENDLY),
				(rs, n) -> new Match(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), user, fresher, limit);
	}

	/** Of these listings, the open ones this person may see, with their employers, in the order given. */
	@Transactional(readOnly = true)
	public List<Match> openListings(UUID user, List<UUID> jobIds) {
		if (jobIds.isEmpty()) return List.of();
		UUID[] ids = jobIds.toArray(UUID[]::new);
		return jdbc.query("""
				SELECT id, company_id FROM jobs WHERE id = ANY (?) AND status = 'ACTIVE' AND deduplication_status = 'CONFIRMED'
				  AND (expires_at IS NULL OR expires_at > now()) AND (owner_user_id IS NULL OR owner_user_id = ?)
				ORDER BY array_position(?, id)
				""", (rs, n) -> new Match(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), ids, user, ids);
	}

	/** Public listings whose employer name contains the text, newest first, for the admin contact finder. */
	@Transactional(readOnly = true)
	public List<Brief> publicListings(String company, int limit) {
		String pattern = "%" + company.strip().toLowerCase(java.util.Locale.ROOT).replace("\\", "\\\\")
				.replace("%", "\\%").replace("_", "\\_") + "%";
		return jdbc.query("""
				SELECT j.id, j.title, c.name, c.id, j.location, j.status
				FROM jobs j JOIN companies c ON c.id = j.company_id
				WHERE j.owner_user_id IS NULL AND c.normalized_name LIKE ? AND j.deduplication_status = 'CONFIRMED'
				ORDER BY (j.status = 'ACTIVE') DESC, j.last_verified_at DESC LIMIT ?
				""", (rs, n) -> new Brief(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
				rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6)), pattern, Math.max(1, Math.min(50, limit)));
	}
}
