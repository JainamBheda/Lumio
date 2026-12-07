package com.lumio.company.api;

import java.math.BigDecimal;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.events.ContactAddressRemoved;
import com.lumio.common.privacy.EmailHash;

/**
 * Publicly published hiring contacts that an operator checked. Lumio never
 * collects them automatically and never guesses an address.
 */
@Service
public class PublicHiringContactService {

	/** Below this, or older than the freshness window, a record is not shown. */
	private static final BigDecimal SHOWN_CONFIDENCE = new BigDecimal("0.6");
	private static final Duration SHOWN_FOR = Duration.ofDays(365);
	private static final int REPORTS_PER_DAY = 10;
	/** The {@link EmailHash} of a stored address, computed in SQL. */
	private static final String HASH_OF_EMAIL = "encode(sha256(convert_to(lower(btrim(p.public_email)), 'UTF8')), 'hex')";
	/** An address that opted out or was removed is never shown again (the list belongs to the contacts module). */
	private static final String NOT_SUPPRESSED = "(p.public_email IS NULL OR NOT EXISTS (SELECT 1 FROM suppression_list s "
			+ "WHERE s.email_hash = " + HASH_OF_EMAIL + "))";

	private final JdbcTemplate jdbc;
	private final Duration retention;
	private final ApplicationEventPublisher events;

	public PublicHiringContactService(JdbcTemplate jdbc,
			@Value("${lumio.contacts.retention-days:730}") int retentionDays, ApplicationEventPublisher events) {
		this.jdbc = jdbc;
		this.retention = Duration.ofDays(Math.max(30, retentionDays));
		this.events = events;
	}

	public record Contact(UUID id, String displayName, String role, String publicEmail, String publicProfileUrl,
			String sourceUrl, String evidenceNote, double confidence, Instant verifiedAt) { }

	public record NewContact(String company, String displayName, String role, String publicEmail,
			String publicProfileUrl, String sourceUrl, String evidenceNote, BigDecimal confidence, boolean verified) { }

	public record Report(UUID id, UUID contactId, String company, String contact, String reason, String note,
			Instant createdAt) { }

	@Transactional(readOnly = true)
	public List<Contact> forCompany(String company) {
		return jdbc.query("""
				SELECT p.id, p.display_name, p.role, p.public_email, p.public_profile_url, p.source_url, p.evidence_note,
				       p.confidence, p.verified_at
				FROM public_hiring_contacts p JOIN companies c ON c.id = p.company_id
				WHERE c.normalized_name = ? AND p.verified_at > ? AND p.confidence >= ? AND
				""" + NOT_SUPPRESSED + " ORDER BY p.verified_at DESC LIMIT 20",
				(rs, n) -> contact(rs), normalize(company), Timestamp.from(Instant.now().minus(SHOWN_FOR)), SHOWN_CONFIDENCE);
	}

	/** Shown records with an address, for contact discovery. */
	@Transactional(readOnly = true)
	public List<Contact> withEmail(UUID companyId) {
		return jdbc.query("""
				SELECT p.id, p.display_name, p.role, p.public_email, p.public_profile_url, p.source_url, p.evidence_note,
				       p.confidence, p.verified_at
				FROM public_hiring_contacts p
				WHERE p.company_id = ? AND p.public_email IS NOT NULL AND p.verified_at > ? AND p.confidence >= ? AND
				""" + NOT_SUPPRESSED + " ORDER BY p.verified_at DESC LIMIT 20",
				(rs, n) -> contact(rs), companyId, Timestamp.from(Instant.now().minus(SHOWN_FOR)), SHOWN_CONFIDENCE);
	}

	/** Deletes every record of an address, for its owner's opt-out. Returns how many were deleted. */
	@Transactional
	public int deleteByEmailHash(String emailHash) {
		return jdbc.update("DELETE FROM public_hiring_contacts p WHERE p.public_email IS NOT NULL AND " + HASH_OF_EMAIL
				+ " = ?", emailHash);
	}

	private static Contact contact(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new Contact(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
				rs.getString(5), rs.getString(6), rs.getString(7), rs.getBigDecimal(8).doubleValue(),
				rs.getTimestamp(9).toInstant());
	}

	@Transactional
	public UUID create(NewContact request) {
		if (!request.verified() || blank(request.company()) || blank(request.evidenceNote()) || request.confidence() == null
				|| request.confidence().signum() < 0 || request.confidence().compareTo(BigDecimal.ONE) > 0
				|| (blank(request.displayName()) && blank(request.role()) && blank(request.publicEmail())
						&& blank(request.publicProfileUrl()))
				|| tooLong(request.displayName(), 160) || tooLong(request.role(), 160) || tooLong(request.publicEmail(), 254)
				|| tooLong(request.evidenceNote(), 500)
				|| (!blank(request.publicEmail()) && !request.publicEmail().matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))) {
			throw invalid();
		}
		requirePublicUrl(request.sourceUrl());
		if (!blank(request.publicProfileUrl())) requirePublicUrl(request.publicProfileUrl());
		if (!blank(request.publicEmail()) && Boolean.TRUE.equals(jdbc.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM suppression_list WHERE email_hash = ?)", Boolean.class,
				EmailHash.of(request.publicEmail())))) {
			throw new ApiException(409, ErrorCodes.CONFLICT, "Address opted out",
					"This address asked not to be contacted through Lumio, so it can't be recorded.");
		}
		List<UUID> company = jdbc.queryForList("SELECT id FROM companies WHERE normalized_name=?", UUID.class,
				normalize(request.company()));
		if (company.isEmpty()) {
			throw new ApiException(404, ErrorCodes.NOT_FOUND, "Company not found", "Add a source company before adding a contact.");
		}
		UUID id = UUID.randomUUID();
		Timestamp now = Timestamp.from(Instant.now());
		jdbc.update("INSERT INTO public_hiring_contacts(id,company_id,display_name,role,public_email,public_profile_url,"
				+ "source_url,evidence_note,confidence,verified_at,created_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
				id, company.get(0), clean(request.displayName()), clean(request.role()), clean(request.publicEmail()),
				clean(request.publicProfileUrl()), request.sourceUrl().strip(), clean(request.evidenceNote()),
				request.confidence(), now, now, now);
		return id;
	}

	@Transactional
	public void report(UUID userId, UUID contactId, String reason, String note) {
		if (!List.of("WRONG", "OUTDATED", "REMOVAL", "OTHER").contains(reason) || tooLong(note, 500)) throw invalid();
		Integer recent = jdbc.queryForObject("SELECT count(*) FROM contact_reports WHERE user_id=? AND created_at>?",
				Integer.class, userId, Timestamp.from(Instant.now().minus(Duration.ofDays(1))));
		if (recent != null && recent >= REPORTS_PER_DAY) {
			throw new ApiException(429, ErrorCodes.RATE_LIMITED, "Too many reports", "Try again tomorrow.");
		}
		Integer exists = jdbc.queryForObject("SELECT count(*) FROM public_hiring_contacts WHERE id=?", Integer.class, contactId);
		if (exists == null || exists == 0) throw notFound();
		jdbc.update("INSERT INTO contact_reports(contact_id,user_id,reason,note) VALUES (?,?,?,?)", contactId, userId,
				reason, clean(note));
	}

	@Transactional(readOnly = true)
	public List<Report> openReports() {
		return jdbc.query("""
				SELECT r.id, r.contact_id, c.name, coalesce(p.display_name, p.role, p.public_email), r.reason, r.note,
				       r.created_at
				FROM contact_reports r
				LEFT JOIN public_hiring_contacts p ON p.id = r.contact_id
				LEFT JOIN companies c ON c.id = p.company_id
				WHERE r.status = 'OPEN' ORDER BY r.created_at LIMIT 100
				""", (rs, n) -> new Report(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
				rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant()));
	}

	/**
	 * Removing deletes the personal details outright; the report keeps only its outcome. A removed address is
	 * suppressed, so contact discovery never finds it again.
	 */
	@Transactional
	public void resolve(UUID reportId, boolean remove) {
		List<UUID> contact = jdbc.query("SELECT contact_id FROM contact_reports WHERE id=? AND status='OPEN'",
				(rs, n) -> rs.getObject(1, UUID.class), reportId);
		if (contact.isEmpty()) throw notFound();
		jdbc.update("UPDATE contact_reports SET status=? WHERE id=? OR (? AND contact_id=? AND status='OPEN')",
				remove ? "REMOVED" : "DISMISSED", reportId, remove, contact.get(0));
		if (remove && contact.get(0) != null) {
			jdbc.queryForList("SELECT public_email FROM public_hiring_contacts WHERE id=? AND public_email IS NOT NULL",
					String.class, contact.get(0)).forEach(email -> events.publishEvent(new ContactAddressRemoved(EmailHash.of(email))));
			jdbc.update("DELETE FROM public_hiring_contacts WHERE id=?", contact.get(0));
		}
	}

	@Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT1H")
	public void purgeExpired() {
		jdbc.update("DELETE FROM public_hiring_contacts WHERE coalesce(verified_at, created_at) < ?",
				Timestamp.from(Instant.now().minus(retention)));
	}

	private static String normalize(String company) {
		return company.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
	}

	private static void requirePublicUrl(String value) {
		try {
			URI uri = URI.create(value.strip());
			String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
			if (List.of("http", "https").contains(String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT))
					&& !host.isEmpty() && uri.getUserInfo() == null && !host.equals("localhost")
					&& !host.endsWith(".local") && !host.endsWith(".internal") && value.length() <= 2048) return;
		}
		catch (RuntimeException ignored) {
			// Reported below.
		}
		throw invalid();
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
	}

	private static boolean tooLong(String value, int max) {
		return value != null && value.length() > max;
	}

	private static String clean(String value) {
		return blank(value) ? null : value.strip();
	}

	private static ApiException invalid() {
		return new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid contact details",
				"Provide publicly published details, a source address and a note of what it shows.");
	}

	private static ApiException notFound() {
		return new ApiException(404, ErrorCodes.NOT_FOUND, "Not found", "The record is unavailable.");
	}
}
