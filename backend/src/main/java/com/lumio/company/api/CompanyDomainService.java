package com.lumio.company.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/**
 * An employer's own web domain and how it was learned. A domain an operator set is never replaced by one worked out
 * from listings; clearing it lets discovery work it out again.
 */
@Service
public class CompanyDomainService {

	/** How the domain was learned. */
	public static final List<String> SOURCES = List.of("OPERATOR", "WEBSITE", "CAREERS_PAGE", "APPLY_URL", "POSTING_EMAIL",
			"POSTING_LINK");

	private final JdbcTemplate jdbc;

	public CompanyDomainService(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** {@code domain} and {@code source} are null until one is known. */
	public record CompanyDomain(UUID companyId, String name, String website, String domain, String source) {

		public boolean setByOperator() {
			return "OPERATOR".equals(source);
		}
	}

	@Transactional(readOnly = true)
	public Optional<CompanyDomain> get(UUID companyId) {
		return jdbc.query("SELECT id, name, website, domain, domain_source FROM companies WHERE id = ?",
				(rs, n) -> new CompanyDomain(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
						rs.getString(5)), companyId).stream().findFirst();
	}

	/** Records a domain worked out from public facts, unless an operator has set one. */
	@Transactional
	public void learned(UUID companyId, String domain, String source) {
		if (!SOURCES.contains(source) || "OPERATOR".equals(source)) throw new IllegalArgumentException("Unknown source");
		jdbc.update("""
				UPDATE companies SET domain = ?, domain_source = ?
				WHERE id = ? AND domain_source IS DISTINCT FROM 'OPERATOR'
				  AND (domain IS DISTINCT FROM ? OR domain_source IS DISTINCT FROM ?)
				""", domain, source, companyId, domain, source);
	}

	/** When the employer's board was last read for its website, if ever. */
	@Transactional(readOnly = true)
	public Optional<Instant> websiteCheckedAt(UUID companyId) {
		return jdbc.query("SELECT website_checked_at FROM companies WHERE id = ? AND website_checked_at IS NOT NULL",
				(rs, n) -> rs.getTimestamp(1).toInstant(), companyId).stream().findFirst();
	}

	/** Records that the employer's board was read, and the website it names, if any. A website already known is kept. */
	@Transactional
	public void websiteChecked(UUID companyId, String website) {
		jdbc.update("UPDATE companies SET website = coalesce(website, ?), website_checked_at = now() WHERE id = ?", website,
				companyId);
	}

	/** An operator's choice; null clears it. */
	@Transactional
	public void setByOperator(UUID companyId, String domain) {
		int updated = domain == null
				? jdbc.update("UPDATE companies SET domain = NULL, domain_source = NULL WHERE id = ?", companyId)
				: jdbc.update("UPDATE companies SET domain = ?, domain_source = 'OPERATOR' WHERE id = ?", domain, companyId);
		if (updated == 0) throw new ApiException(404, ErrorCodes.NOT_FOUND, "Not found", "The company is unavailable.");
	}
}
