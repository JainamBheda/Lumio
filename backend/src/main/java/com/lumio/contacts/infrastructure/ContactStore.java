package com.lumio.contacts.infrastructure;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.lumio.contacts.domain.ContactRanking;
import com.lumio.contacts.domain.ContactSource;
import com.lumio.contacts.domain.ContactType;

/** Stored contacts, site checks, mail domain checks, discovery runs and the suppression list. */
@Repository
public class ContactStore {

	private static final String NOT_SUPPRESSED =
			"NOT EXISTS (SELECT 1 FROM suppression_list s WHERE s.email_hash = c.email_hash)";
	private static final String COLUMNS = "c.id, c.email, c.email_hash, c.name, c.role, c.contact_type, c.source, "
			+ "c.job_id, c.owner_user_id, c.source_url, c.evidence, c.confidence, c.verification_status, c.flags, "
			+ "c.checked_at, c.operator_contact_id";

	private final JdbcTemplate jdbc;

	public ContactStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public record StoredContact(UUID id, String email, String emailHash, String name, String role, ContactType type,
			ContactSource source, UUID jobId, UUID ownerUserId, String sourceUrl, String evidence, double confidence,
			String verification, List<String> flags, Instant checkedAt, UUID operatorContactId) {

		public boolean usable() {
			return "PUBLISHED".equals(verification) || "OPERATOR_CHECKED".equals(verification);
		}
	}

	public record NewContact(UUID companyId, UUID ownerUserId, UUID jobId, UUID operatorContactId, String email,
			String emailHash, String name, String role, ContactType type, ContactSource source, String sourceUrl,
			String evidence, double confidence, String verification, Set<ContactRanking.Flag> flags) { }

	public record SiteCheck(String domain, String outcome, int pagesRead, Instant checkedAt) { }

	public record MailDomain(Boolean acceptsMail, boolean disposable, Instant checkedAt) { }

	/** Serialises discovery per employer for the rest of the transaction. */
	public void lockCompany(UUID companyId) {
		jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
				(org.springframework.jdbc.core.ResultSetExtractor<Object>) rs -> null, "contacts:" + companyId);
	}

	/** Addresses a listing's reader may see: the employer's public ones, plus those from their own private listings. */
	public List<StoredContact> visible(UUID companyId, UUID owner) {
		return jdbc.query("SELECT " + COLUMNS + " FROM company_contacts c WHERE c.company_id = ? "
				+ "AND (c.owner_user_id IS NULL OR c.owner_user_id = ?) AND " + NOT_SUPPRESSED + " ORDER BY c.checked_at DESC",
				ContactStore::contact, companyId, owner);
	}

	public List<StoredContact> byIds(Collection<UUID> ids) {
		if (ids.isEmpty()) return List.of();
		String marks = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
		return jdbc.query("SELECT " + COLUMNS + " FROM company_contacts c WHERE c.id IN (" + marks + ")",
				ContactStore::contact, ids.toArray());
	}

	public UUID upsert(NewContact contact) {
		return jdbc.queryForObject("""
				INSERT INTO company_contacts (company_id, owner_user_id, job_id, operator_contact_id, email, email_hash,
				    name, role, contact_type, source, source_url, evidence, confidence, verification_status, flags, checked_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, coalesce(string_to_array(?, ','), '{}'), now())
				ON CONFLICT (company_id, owner_user_id, source, job_id, email_hash) DO UPDATE SET
				    operator_contact_id = EXCLUDED.operator_contact_id, name = EXCLUDED.name, role = EXCLUDED.role,
				    contact_type = EXCLUDED.contact_type, source_url = EXCLUDED.source_url, evidence = EXCLUDED.evidence,
				    confidence = EXCLUDED.confidence, verification_status = EXCLUDED.verification_status,
				    flags = EXCLUDED.flags, checked_at = EXCLUDED.checked_at
				RETURNING id
				""", UUID.class, contact.companyId(), contact.ownerUserId(), contact.jobId(), contact.operatorContactId(),
				contact.email(), contact.emailHash(), contact.name(), contact.role(), contact.type().name(),
				contact.source().name(), contact.sourceUrl(), contact.evidence(), contact.confidence(), contact.verification(),
				String.join(",", contact.flags().stream().map(Enum::name).sorted().toList()));
	}

	/** Removes addresses a posting no longer gives. */
	public int keepOnlyPosting(UUID jobId, Collection<String> hashes) {
		return deleteExcept("DELETE FROM company_contacts WHERE source = 'JOB_POSTING' AND job_id = ?", jobId, hashes);
	}

	/** Counts one call to an address finder provider this month (UTC), unless its quota is already used. */
	public boolean useFinderCall(String provider, int monthlyQuota) {
		if (monthlyQuota <= 0) return false;
		Integer calls = jdbc.query("""
				INSERT INTO email_finder_usage(provider, month, calls)
				VALUES (?, date_trunc('month', now() AT TIME ZONE 'UTC')::date, 1)
				ON CONFLICT (provider, month) DO UPDATE SET calls = email_finder_usage.calls + 1
				WHERE email_finder_usage.calls < ?
				RETURNING calls
				""", rs -> rs.next() ? rs.getInt(1) : null, provider, monthlyQuota);
		return calls != null;
	}

	/** When an address finder provider was last asked about the employer, if ever. */
	public Optional<Instant> finderCheckedAt(UUID companyId) {
		return jdbc.query("SELECT checked_at FROM email_finder_checks WHERE company_id = ?",
				(rs, n) -> rs.getTimestamp(1).toInstant(), companyId).stream().findFirst();
	}

	public void saveFinderCheck(UUID companyId, String provider, String outcome) {
		jdbc.update("""
				INSERT INTO email_finder_checks(company_id, provider, outcome, checked_at) VALUES (?, ?, ?, now())
				ON CONFLICT (company_id) DO UPDATE SET provider = EXCLUDED.provider, outcome = EXCLUDED.outcome, checked_at = now()
				""", companyId, provider, outcome);
	}

	/** Calls made to each address finder provider this month (UTC). */
	public Map<String, Integer> finderCallsThisMonth() {
		Map<String, Integer> calls = new java.util.LinkedHashMap<>();
		jdbc.query("SELECT provider, calls FROM email_finder_usage WHERE month = date_trunc('month', now() AT TIME ZONE 'UTC')::date "
				+ "ORDER BY provider", (org.springframework.jdbc.core.RowCallbackHandler) rs -> calls.put(rs.getString(1), rs.getInt(2)));
		return calls;
	}

	/** Removes addresses the employer's site no longer shows. */
	public int keepOnlySite(UUID companyId, Collection<String> hashes) {
		return deleteExcept("DELETE FROM company_contacts WHERE source = 'COMPANY_SITE' AND company_id = ? "
				+ "AND owner_user_id IS NULL", companyId, hashes);
	}

	/** Removes mirrors of operator records that are gone or no longer shown. */
	public int keepOnlyOperator(UUID companyId, Collection<UUID> operatorIds) {
		if (operatorIds.isEmpty()) {
			return jdbc.update("DELETE FROM company_contacts WHERE source = 'OPERATOR' AND company_id = ?", companyId);
		}
		String marks = String.join(",", java.util.Collections.nCopies(operatorIds.size(), "?"));
		Object[] args = new Object[operatorIds.size() + 1];
		args[0] = companyId;
		int i = 1;
		for (UUID id : operatorIds) args[i++] = id;
		return jdbc.update("DELETE FROM company_contacts WHERE source = 'OPERATOR' AND company_id = ? "
				+ "AND operator_contact_id NOT IN (" + marks + ")", args);
	}

	private int deleteExcept(String delete, UUID id, Collection<String> hashes) {
		if (hashes.isEmpty()) return jdbc.update(delete, id);
		String marks = String.join(",", java.util.Collections.nCopies(hashes.size(), "?"));
		Object[] args = new Object[hashes.size() + 1];
		args[0] = id;
		int i = 1;
		for (String hash : hashes) args[i++] = hash;
		return jdbc.update(delete + " AND email_hash NOT IN (" + marks + ")", args);
	}

	/** Addresses the employer's public postings gave, to work out its domain. */
	public List<String> publicPostingEmails(UUID companyId) {
		return jdbc.queryForList("SELECT DISTINCT email FROM company_contacts WHERE company_id = ? AND source = 'JOB_POSTING' "
				+ "AND owner_user_id IS NULL LIMIT 50", String.class, companyId);
	}

	public Optional<SiteCheck> siteCheck(UUID companyId) {
		return jdbc.query("SELECT domain, outcome, pages_read, checked_at FROM contact_site_checks WHERE company_id = ?",
				(rs, n) -> new SiteCheck(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getTimestamp(4).toInstant()),
				companyId).stream().findFirst();
	}

	public void saveSiteCheck(UUID companyId, String domain, String outcome, int pagesRead) {
		jdbc.update("""
				INSERT INTO contact_site_checks (company_id, domain, outcome, pages_read, checked_at) VALUES (?, ?, ?, ?, now())
				ON CONFLICT (company_id) DO UPDATE SET domain = EXCLUDED.domain, outcome = EXCLUDED.outcome,
				    pages_read = EXCLUDED.pages_read, checked_at = EXCLUDED.checked_at
				""", companyId, domain, outcome, pagesRead);
	}

	public Optional<MailDomain> mailDomain(String domain, Duration maxAge) {
		return jdbc.query("SELECT accepts_mail, disposable, checked_at FROM email_domains WHERE domain = ? AND checked_at > ?",
				(rs, n) -> new MailDomain((Boolean) rs.getObject(1), rs.getBoolean(2), rs.getTimestamp(3).toInstant()),
				domain, Timestamp.from(Instant.now().minus(maxAge))).stream().findFirst();
	}

	public void saveMailDomain(String domain, Boolean acceptsMail, boolean disposable) {
		jdbc.update("""
				INSERT INTO email_domains (domain, accepts_mail, disposable, checked_at) VALUES (?, ?, ?, now())
				ON CONFLICT (domain) DO UPDATE SET accepts_mail = EXCLUDED.accepts_mail, disposable = EXCLUDED.disposable,
				    checked_at = EXCLUDED.checked_at
				""", domain, acceptsMail, disposable);
	}

	public Set<String> suppressedAmong(Collection<String> hashes) {
		if (hashes.isEmpty()) return Set.of();
		String marks = String.join(",", java.util.Collections.nCopies(hashes.size(), "?"));
		return new HashSet<>(jdbc.queryForList("SELECT email_hash FROM suppression_list WHERE email_hash IN (" + marks + ")",
				String.class, hashes.toArray()));
	}

	public boolean suppressed(String hash) {
		return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM suppression_list WHERE email_hash = ?)",
				Boolean.class, hash));
	}

	/** Adds an address to the suppression list; an existing entry keeps its first reason. */
	public void suppress(String hash, String reason) {
		jdbc.update("INSERT INTO suppression_list (email_hash, reason) VALUES (?, ?) ON CONFLICT (email_hash) DO NOTHING",
				hash, reason);
	}

	public int deleteByHash(String hash) {
		return jdbc.update("DELETE FROM company_contacts WHERE email_hash = ?", hash);
	}

	public UUID saveRun(UUID companyId, UUID jobId, String trigger, String outcome, UUID bestContactId, String stepsJson,
			long durationMs) {
		return jdbc.queryForObject("""
				INSERT INTO contact_discovery_runs (company_id, job_id, trigger, outcome, best_contact_id, steps, duration_ms)
				VALUES (?, ?, ?, ?, ?, ?::jsonb, ?) RETURNING id
				""", UUID.class, companyId, jobId, trigger, outcome, bestContactId, stepsJson,
				(int) Math.min(Integer.MAX_VALUE, Math.max(0, durationMs)));
	}

	/**
	 * Of these employers, those with an address the search would use that this reader may see (see the
	 * {@code company_contact_presence} view).
	 */
	public Set<UUID> companiesWithContact(Collection<UUID> companyIds, UUID reader) {
		if (companyIds.isEmpty()) return Set.of();
		String marks = String.join(",", java.util.Collections.nCopies(companyIds.size(), "?"));
		Object[] args = new Object[companyIds.size() + 1];
		int i = 0;
		for (UUID id : companyIds) args[i++] = id;
		args[i] = reader;
		return new HashSet<>(jdbc.queryForList("SELECT DISTINCT company_id FROM company_contact_presence WHERE company_id IN ("
				+ marks + ") AND (owner_user_id IS NULL OR owner_user_id = ?)", UUID.class, args));
	}

	/** Of these listings, those searched since a moment, whatever started the search. */
	public Set<UUID> searchedSince(Collection<UUID> jobIds, Instant since) {
		if (jobIds.isEmpty()) return Set.of();
		String marks = String.join(",", java.util.Collections.nCopies(jobIds.size(), "?"));
		Object[] args = new Object[jobIds.size() + 1];
		int i = 0;
		for (UUID id : jobIds) args[i++] = id;
		args[i] = Timestamp.from(since);
		return new HashSet<>(jdbc.queryForList("SELECT DISTINCT job_id FROM contact_discovery_runs WHERE job_id IN (" + marks
				+ ") AND created_at > ?", UUID.class, args));
	}

	/**
	 * Employers that need no search for now: searched since a moment with their job board already read for a website,
	 * or with an address everyone may use.
	 */
	public Set<UUID> searchedEmployers(Instant since) {
		return new HashSet<>(jdbc.queryForList("""
				SELECT r.company_id FROM contact_discovery_runs r JOIN companies c ON c.id = r.company_id
				WHERE r.created_at > ? AND (c.website IS NOT NULL OR c.domain IS NOT NULL OR c.website_checked_at IS NOT NULL)
				UNION SELECT company_id FROM company_contact_presence WHERE owner_user_id IS NULL
				""", UUID.class, Timestamp.from(since)));
	}

	/** Run totals and timing since a moment: runs, found, generic, needs-you, p50 and p95 milliseconds. */
	public Map<String, Object> runTotals(Instant since) {
		return jdbc.queryForMap("""
				SELECT count(*) AS runs,
				       count(*) FILTER (WHERE outcome = 'FOUND') AS found,
				       count(*) FILTER (WHERE outcome = 'GENERIC') AS generic,
				       count(*) FILTER (WHERE outcome = 'NEEDS_USER') AS needs_user,
				       coalesce(percentile_cont(0.5) WITHIN GROUP (ORDER BY duration_ms), 0) AS p50,
				       coalesce(percentile_cont(0.95) WITHIN GROUP (ORDER BY duration_ms), 0) AS p95
				FROM contact_discovery_runs WHERE created_at > ?
				""", Timestamp.from(since));
	}

	public record StepCount(String step, String status, long runs) { }

	public List<StepCount> stepCounts(Instant since) {
		return jdbc.query("""
				SELECT s ->> 'step', s ->> 'status', count(*)
				FROM contact_discovery_runs r CROSS JOIN LATERAL jsonb_array_elements(r.steps) s
				WHERE r.created_at > ? GROUP BY 1, 2 ORDER BY 1, 2
				""", (rs, n) -> new StepCount(rs.getString(1), rs.getString(2), rs.getLong(3)), Timestamp.from(since));
	}

	/** Serialises link requests for one address, so parallel requests can't pass the daily limit together. */
	public void lockOptOutRequests(String hash) {
		jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
				(org.springframework.jdbc.core.ResultSetExtractor<Object>) rs -> null, "opt-out:" + hash);
	}

	/** Opt-out links sent to an address since a moment. */
	public int optOutRequestsSince(String hash, Instant since) {
		Integer count = jdbc.queryForObject("SELECT count(*) FROM opt_out_requests WHERE email_hash = ? AND created_at > ?",
				Integer.class, hash, Timestamp.from(since));
		return count == null ? 0 : count;
	}

	public void recordOptOutRequest(String hash) {
		jdbc.update("INSERT INTO opt_out_requests (email_hash) VALUES (?)", hash);
	}

	/** Old operational rows and stale contacts; see docs/job-outreach.md for the periods. */
	public void purge(Duration runs, Duration siteContacts, Duration closedPostingContacts) {
		Instant now = Instant.now();
		jdbc.update("DELETE FROM contact_discovery_runs WHERE created_at < ?", Timestamp.from(now.minus(runs)));
		jdbc.update("DELETE FROM opt_out_requests WHERE created_at < ?", Timestamp.from(now.minus(Duration.ofDays(1))));
		jdbc.update("DELETE FROM email_domains WHERE checked_at < ?", Timestamp.from(now.minus(Duration.ofDays(30))));
		jdbc.update("DELETE FROM company_contacts WHERE source = 'COMPANY_SITE' AND checked_at < ?",
				Timestamp.from(now.minus(siteContacts)));
		jdbc.update("""
				DELETE FROM company_contacts c USING jobs j
				WHERE c.job_id = j.id AND c.source = 'JOB_POSTING' AND j.status = 'CLOSED' AND c.checked_at < ?
				""", Timestamp.from(now.minus(closedPostingContacts)));
	}

	private static StoredContact contact(ResultSet rs, int row) throws SQLException {
		Array flags = rs.getArray(14);
		List<String> flagList = flags == null ? List.of() : List.of((String[]) flags.getArray());
		return new StoredContact(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
				rs.getString(5), ContactType.valueOf(rs.getString(6)), ContactSource.valueOf(rs.getString(7)),
				rs.getObject(8, UUID.class), rs.getObject(9, UUID.class), rs.getString(10), rs.getString(11),
				rs.getBigDecimal(12).doubleValue(), rs.getString(13), flagList, rs.getTimestamp(15).toInstant(),
				rs.getObject(16, UUID.class));
	}
}
