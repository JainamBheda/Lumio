package com.lumio.company.api;

import java.net.URI;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * An employer's logo and public facts. The logo comes from the employer's own site; headquarters and size come from
 * Wikidata (CC0), matched only by the official website, with the date Wikidata gives for the size. Nothing is guessed:
 * a fact Lumio couldn't match stays empty.
 */
@Service
public class CompanyInfoService {

	public static final int MAX_LOGO_BYTES = 256 * 1024;
	public static final Set<String> LOGO_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp", "image/x-icon");

	private final JdbcTemplate jdbc;

	public CompanyInfoService(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** An employer to look up: its id, name and own domain. */
	public record Target(UUID companyId, String name, String domain) { }

	public record Logo(String contentType, byte[] bytes, String sha256, Instant fetchedAt) { }

	/**
	 * What Wikidata says, or nulls. {@code employeesAsOf} is the "point in time" Wikidata gives for the count, null
	 * when it gives none.
	 */
	public record WikidataFacts(String wikidataId, String hqLocation, String hqCountry, Integer employees,
			LocalDate employeesAsOf) { }

	/** Facts for a job page; {@code wikidataId} says where headquarters and size came from. */
	public record CompanyFacts(String website, String hqLocation, String hqCountry, Integer employees,
			LocalDate employeesAsOf, String wikidataId) { }

	/** Of these employers, those with a stored logo. */
	@Transactional(readOnly = true)
	public Set<UUID> withLogo(Collection<UUID> companyIds) {
		if (companyIds.isEmpty()) return Set.of();
		return new HashSet<>(jdbc.queryForList("SELECT company_id FROM company_logos WHERE company_id = ANY(?::uuid[])",
				UUID.class, uuidArray(companyIds)));
	}

	@Transactional(readOnly = true)
	public Optional<Logo> logo(UUID companyId) {
		return jdbc.query("SELECT content_type, bytes, sha256, fetched_at FROM company_logos WHERE company_id = ?",
				(rs, n) -> new Logo(rs.getString(1), rs.getBytes(2), rs.getString(3), rs.getTimestamp(4).toInstant()), companyId)
				.stream().findFirst();
	}

	/** Facts worth showing, or empty when there are none. */
	@Transactional(readOnly = true)
	public Optional<CompanyFacts> facts(UUID companyId) {
		return jdbc.query("""
				SELECT website, hq_location, hq_country, employee_count, employee_count_as_of, wikidata_id
				FROM companies WHERE id = ?
				""", (rs, n) -> new CompanyFacts(rs.getString(1), rs.getString(2), rs.getString(3),
				(Integer) rs.getObject(4), rs.getDate(5) == null ? null : rs.getDate(5).toLocalDate(), rs.getString(6)), companyId)
				.stream().findFirst()
				.filter(f -> f.website() != null || f.hqLocation() != null || f.hqCountry() != null || f.employees() != null);
	}

	/**
	 * Of these employers, up to {@code limit} that have a known domain (or website) and weren't looked up within
	 * {@code refresh}, longest-waiting first.
	 */
	@Transactional(readOnly = true)
	public List<Target> due(Collection<UUID> companyIds, Duration refresh, int limit) {
		if (companyIds.isEmpty()) return List.of();
		return jdbc.query("""
				SELECT id, name, domain, website FROM companies
				WHERE id = ANY(?::uuid[]) AND (domain IS NOT NULL OR website IS NOT NULL)
				  AND (info_checked_at IS NULL OR info_checked_at < ?)
				ORDER BY info_checked_at NULLS FIRST, name LIMIT ?
				""", (rs, n) -> new Target(rs.getObject(1, UUID.class), rs.getString(2),
				rs.getString(3) != null ? rs.getString(3) : host(rs.getString(4))), uuidArray(companyIds),
				Timestamp.from(Instant.now().minus(refresh)), Math.max(1, limit))
				.stream().filter(target -> target.domain() != null).toList();
	}

	@Transactional(readOnly = true)
	public Optional<Target> target(UUID companyId) {
		return jdbc.query("SELECT id, name, domain, website FROM companies WHERE id = ?", (rs, n) -> new Target(
				rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3) != null ? rs.getString(3) : host(rs.getString(4))),
				companyId).stream().findFirst().filter(target -> target.domain() != null);
	}

	/** Stores the logo read from the employer's own site, replacing an earlier one. */
	@Transactional
	public void saveLogo(UUID companyId, String contentType, byte[] bytes, String sha256, String sourceUrl) {
		if (!LOGO_TYPES.contains(contentType) || bytes.length == 0 || bytes.length > MAX_LOGO_BYTES) {
			throw new IllegalArgumentException("Unsupported logo");
		}
		jdbc.update("""
				INSERT INTO company_logos(company_id, content_type, sha256, bytes, source_url, fetched_at)
				VALUES (?, ?, ?, ?, ?, now())
				ON CONFLICT (company_id) DO UPDATE SET content_type = excluded.content_type, sha256 = excluded.sha256,
				  bytes = excluded.bytes, source_url = excluded.source_url, fetched_at = now()
				""", companyId, contentType, sha256, bytes, sourceUrl);
	}

	/**
	 * Records a lookup. {@code facts} replaces what Wikidata said before (null clears it, when the site no longer
	 * matches one item); a failed lookup passes {@code keepFacts} so earlier facts stay.
	 */
	@Transactional
	public void checked(UUID companyId, WikidataFacts facts, boolean keepFacts) {
		if (keepFacts) {
			jdbc.update("UPDATE companies SET info_checked_at = now() WHERE id = ?", companyId);
			return;
		}
		WikidataFacts f = facts == null ? new WikidataFacts(null, null, null, null, null) : facts;
		jdbc.update("""
				UPDATE companies SET wikidata_id = ?, hq_location = ?, hq_country = ?, employee_count = ?,
				  employee_count_as_of = ?, info_checked_at = now()
				WHERE id = ?
				""", f.wikidataId(), clip(f.hqLocation(), 160), clip(f.hqCountry(), 80),
				f.employees() != null && f.employees() > 0 ? f.employees() : null,
				f.employeesAsOf() == null ? null : Date.valueOf(f.employeesAsOf()), companyId);
	}

	/**
	 * Hosts that belong to job platforms, social networks or site builders rather than to one employer. A website on
	 * one of them would give the platform's logo and Wikidata entry, so it is never used.
	 */
	private static final java.util.regex.Pattern SHARED_HOSTS = java.util.regex.Pattern.compile(
			"(^|\\.)(greenhouse\\.io|lever\\.co|ashbyhq\\.com|smartrecruiters\\.com|workable\\.com|recruitee\\.com"
					+ "|personio\\.(de|com)|myworkdayjobs\\.com|workday\\.com|jobicy\\.com|remoteok\\.com|adzuna\\.[a-z.]+"
					+ "|jooble\\.org|linkedin\\.com|naukri\\.com|indeed\\.[a-z.]+|glassdoor\\.[a-z.]+|wellfound\\.com"
					+ "|instahyre\\.com|internshala\\.com|facebook\\.com|instagram\\.com|x\\.com|twitter\\.com|youtube\\.com"
					+ "|github\\.com|github\\.io|medium\\.com|notion\\.site|wixsite\\.com|wordpress\\.com|blogspot\\.com"
					+ "|google\\.com|sites\\.google\\.com|carrd\\.co|webflow\\.io)$");

	/** The host of a website without a leading www, or null when it isn't the employer's own. */
	static String host(String website) {
		if (website == null || website.isBlank()) return null;
		try {
			String host = URI.create(website.strip()).getHost();
			if (host == null) return null;
			host = host.toLowerCase(Locale.ROOT).replaceAll("\\.$", "");
			if (SHARED_HOSTS.matcher(host).find()) return null;
			return host.startsWith("www.") ? host.substring(4) : host;
		}
		catch (IllegalArgumentException exception) {
			return null;
		}
	}

	/** A uuid[] literal; the values are UUIDs, so nothing needs quoting. */
	private static String uuidArray(Collection<UUID> ids) {
		return "{" + String.join(",", ids.stream().map(UUID::toString).toList()) + "}";
	}

	private static String clip(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max);
	}
}
