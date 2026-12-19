package com.lumio.outreach.infrastructure;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes {@code outreach_drafts}. Every write that depends on a draft's state runs after {@link #lock} in
 * the caller's transaction, so a background worker and the candidate never change the same draft at once.
 */
@Repository
public class DraftStore {

	/**
	 * A draft with the listing's title and employer. Recipient fields are null until an address is chosen.
	 *
	 * @param followUpTo the sent email this one follows up, with {@code followUpNumber} 1 for the first
	 * @param followUpsSent follow-ups to this email that went out; {@code lastSentAt} is when the latest of them, or the
	 * email itself, did
	 * @param followUpBlocked a follow-up is open or bounced, or the application has moved on in the tracker
	 */
	public record Row(UUID id, UUID userId, UUID jobId, String jobTitle, String company, String draftType, String style,
			String status, String subject, String content, String generator, String aiModel, String promptVersion,
			Instant aiConsentAt, int version, UUID batchId, UUID reservationId, UUID contactId, String recipientEmail,
			String recipientHash, String recipientName, String recipientRole, String recipientSource,
			String recipientSourceUrl, BigDecimal recipientConfidence, String errorCode, String notice, int rewriteCount,
			Instant readyAt, Instant sentAt, Instant statusChangedAt, Instant createdAt, Instant updatedAt, String sentVia,
			Instant bouncedAt, boolean attachCv, String cvFilename, UUID followUpTo, Integer followUpNumber, Instant repliedAt,
			int followUpsSent, Instant lastSentAt, boolean followUpBlocked) {

		public boolean styled() {
			return style != null;
		}

		/** The subject this email goes out with. */
		public String subjectLine() {
			return subject == null || subject.isBlank() ? "Application: " + jobTitle : subject;
		}
	}

	/** Who an email goes to, copied from a found contact or typed by the candidate. */
	public record Recipient(UUID contactId, String email, String hash, String name, String role, String source,
			String sourceUrl, BigDecimal confidence) { }

	/** What a writer produced. */
	public record Written(String subject, String content, String generator, String model, String promptVersion,
			String notice) { }

	private static final String SELECT = """
			SELECT d.id, d.user_id, d.job_id, j.title, c.name, d.draft_type, d.style, d.status, d.subject, d.content,
			       d.generator, d.ai_model, d.prompt_version, d.ai_consent_at, d.version, d.batch_id, d.reservation_id,
			       d.contact_id, d.recipient_email, d.recipient_hash, d.recipient_name, d.recipient_role, d.recipient_source,
			       d.recipient_source_url, d.recipient_confidence, d.error_code, d.notice, d.rewrite_count, d.ready_at,
			       d.sent_at, d.status_changed_at, d.created_at, d.updated_at, d.sent_via, d.bounced_at, d.attach_cv,
			       d.cv_filename, d.follow_up_to, d.follow_up_number, d.replied_at, f.sent, greatest(d.sent_at, f.last_sent_at),
			       f.blocked OR coalesce(a.stage NOT IN ('SAVED', 'PREPARING', 'APPLIED'), false)
			FROM outreach_drafts d JOIN jobs j ON j.id = d.job_id JOIN companies c ON c.id = j.company_id
			LEFT JOIN applications a ON a.user_id = d.user_id AND a.job_id = d.job_id
			CROSS JOIN LATERAL (
			    SELECT count(*) FILTER (WHERE n.status = 'SENT') AS sent, max(n.sent_at) AS last_sent_at,
			           coalesce(bool_or(n.status NOT IN ('SENT', 'CLOSED') OR n.bounced_at IS NOT NULL), false) AS blocked
			    FROM outreach_drafts n WHERE n.follow_up_to = d.id) f
			""";

	private final JdbcTemplate jdbc;

	public DraftStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** A draft written on request (cover letter, note...): ready at once, no style. */
	public void insertWritten(UUID id, UUID userId, UUID jobId, String draftType, Instant consentAt, Written text,
			int version) {
		jdbc.update("""
				INSERT INTO outreach_drafts (id, user_id, job_id, draft_type, content, ai_consent_at, ai_model, prompt_version,
				    subject, generator, version, status, ready_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'READY', now())
				""", id, userId, jobId, draftType, text.content(), ts(consentAt), text.model(), text.promptVersion(),
				text.subject(), text.generator(), version);
	}

	/** A styled email waiting to be written, holding a credit. */
	public void insertQueued(UUID id, UUID userId, UUID jobId, String style, UUID batchId, Instant consentAt,
			UUID reservationId, String promptVersion) {
		jdbc.update("""
				INSERT INTO outreach_drafts (id, user_id, job_id, draft_type, content, ai_consent_at, ai_model, prompt_version,
				    generator, style, status, batch_id, reservation_id)
				VALUES (?, ?, ?, 'EMAIL', '', ?, 'none', ?, 'TEMPLATE', ?, 'QUEUED', ?, ?)
				""", id, userId, jobId, ts(consentAt), promptVersion, style, batchId, reservationId);
	}

	/** A written follow-up to a sent email: same listing, style and recipient, and no CV unless the candidate adds it. */
	public void insertFollowUp(UUID id, UUID followUpTo, int number, Written text) {
		jdbc.update("""
				INSERT INTO outreach_drafts (id, user_id, job_id, draft_type, content, ai_model, prompt_version, subject,
				    generator, style, status, ready_at, contact_id, recipient_email, recipient_hash, recipient_name,
				    recipient_role, recipient_source, recipient_source_url, recipient_confidence, follow_up_to,
				    follow_up_number, attach_cv)
				SELECT ?, user_id, job_id, draft_type, ?, ?, ?, ?, ?, style, 'READY', now(), contact_id, recipient_email,
				    recipient_hash, recipient_name, recipient_role, recipient_source, recipient_source_url,
				    recipient_confidence, id, ?, false
				FROM outreach_drafts WHERE id = ?
				""", id, text.content(), text.model(), text.promptVersion(), clip(text.subject(), 200), text.generator(), number,
				followUpTo);
	}

	public Optional<Row> find(UUID id) {
		return jdbc.query(SELECT + " WHERE d.id = ?", DraftStore::row, id).stream().findFirst();
	}

	public Optional<Row> findOwned(UUID id, UUID userId) {
		return jdbc.query(SELECT + " WHERE d.id = ? AND d.user_id = ?", DraftStore::row, id, userId).stream().findFirst();
	}

	/** Locks the draft row for the rest of the transaction. */
	public Optional<Row> lock(UUID id) {
		List<UUID> locked = jdbc.queryForList("SELECT id FROM outreach_drafts WHERE id = ? FOR UPDATE", UUID.class, id);
		return locked.isEmpty() ? Optional.empty() : find(id);
	}

	public Optional<Row> lockOwned(UUID id, UUID userId) {
		List<UUID> locked = jdbc.queryForList("SELECT id FROM outreach_drafts WHERE id = ? AND user_id = ? FOR UPDATE",
				UUID.class, id, userId);
		return locked.isEmpty() ? Optional.empty() : find(id);
	}

	/** Follow-ups to an email that haven't gone out or been closed, locked for the rest of the transaction. */
	public List<Row> lockOpenFollowUps(UUID followUpTo) {
		return jdbc.queryForList("SELECT id FROM outreach_drafts WHERE follow_up_to = ? AND status NOT IN ('SENT', 'CLOSED') "
				+ "FOR UPDATE", UUID.class, followUpTo).stream().map(this::find).flatMap(Optional::stream).toList();
	}

	public List<Row> list(UUID userId) {
		return jdbc.query(SELECT + " WHERE d.user_id = ? ORDER BY d.updated_at DESC, d.id", DraftStore::row, userId);
	}

	public long count(UUID userId) {
		Long count = jdbc.queryForObject("SELECT count(*) FROM outreach_drafts WHERE user_id = ?", Long.class, userId);
		return count == null ? 0 : count;
	}

	public record StyledJob(UUID jobId, UUID draftId, String status) { }

	/** Each listing the candidate has an application email for, most recently changed first. */
	public List<StyledJob> styledJobs(UUID userId) {
		return jdbc.query("SELECT job_id, id, status FROM outreach_drafts WHERE user_id = ? AND style IS NOT NULL "
				+ "AND follow_up_to IS NULL ORDER BY updated_at DESC, id", (rs, n) -> new StyledJob(rs.getObject(1, UUID.class),
				rs.getObject(2, UUID.class), rs.getString(3)), userId);
	}

	/** The application email for a listing; follow-ups to it don't count. */
	public Optional<Row> styledForJob(UUID userId, UUID jobId) {
		return jdbc.query(SELECT + " WHERE d.user_id = ? AND d.job_id = ? AND d.style IS NOT NULL AND d.follow_up_to IS NULL",
				DraftStore::row, userId, jobId).stream().findFirst();
	}

	public void moveTo(UUID id, String status) {
		jdbc.update("UPDATE outreach_drafts SET status = ?, status_changed_at = now(), updated_at = now() WHERE id = ?",
				status, id);
	}

	/** Back in the queue after a failure, with a new credit hold (and possibly a new style and batch). */
	public void requeue(UUID id, String style, UUID batchId, UUID reservationId, Instant consentAt) {
		jdbc.update("""
				UPDATE outreach_drafts SET status = 'QUEUED', style = ?, batch_id = ?, reservation_id = ?, ai_consent_at = ?,
				    subject = NULL, content = '', error_code = NULL, notice = NULL, status_changed_at = now(), updated_at = now()
				WHERE id = ?
				""", style, batchId, reservationId, ts(consentAt), id);
	}

	/** The text of an email still being prepared, shown while its address is looked for. */
	public void preview(UUID id, Written text) {
		jdbc.update("UPDATE outreach_drafts SET subject = ?, content = ?, updated_at = now() WHERE id = ?",
				clip(text.subject(), 200), text.content(), id);
	}

	public void recipient(UUID id, Recipient to) {
		jdbc.update("""
				UPDATE outreach_drafts SET contact_id = ?, recipient_email = ?, recipient_hash = ?, recipient_name = ?,
				    recipient_role = ?, recipient_source = ?, recipient_source_url = ?, recipient_confidence = ?, updated_at = now()
				WHERE id = ?
				""", to.contactId(), to.email(), to.hash(), to.name(), to.role(), to.source(), to.sourceUrl(), to.confidence(), id);
	}

	/** The written email and the state it leaves the draft in. */
	public void finish(UUID id, String status, Written text, String errorCode) {
		jdbc.update("""
				UPDATE outreach_drafts SET status = ?, subject = ?, content = ?, generator = ?, ai_model = ?, prompt_version = ?,
				    notice = ?, error_code = ?, reservation_id = NULL,
				    ready_at = CASE WHEN ? = 'READY' THEN now() ELSE ready_at END,
				    status_changed_at = now(), updated_at = now()
				WHERE id = ?
				""", status, clip(text.subject(), 200), text.content(), text.generator(), text.model(), text.promptVersion(),
				clip(text.notice(), 300), errorCode, status, id);
	}

	public void fail(UUID id, String errorCode, String notice) {
		jdbc.update("""
				UPDATE outreach_drafts SET status = 'FAILED', error_code = ?, notice = ?, reservation_id = NULL,
				    status_changed_at = now(), updated_at = now() WHERE id = ?
				""", errorCode, clip(notice, 300), id);
	}

	/** An address was added to a draft that was waiting for one. */
	public void ready(UUID id) {
		jdbc.update("""
				UPDATE outreach_drafts SET status = 'READY', ready_at = coalesce(ready_at, now()), error_code = NULL, notice = NULL,
				    status_changed_at = now(), updated_at = now() WHERE id = ?
				""", id);
	}

	public void edit(UUID id, String subject, String content) {
		jdbc.update("UPDATE outreach_drafts SET subject = ?, content = ?, updated_at = now() WHERE id = ?", subject, content, id);
	}

	public void rewritten(UUID id, String style, Written text, boolean counted, Instant consentAt) {
		jdbc.update("""
				UPDATE outreach_drafts SET style = ?, subject = ?, content = ?, generator = ?, ai_model = ?, prompt_version = ?,
				    notice = ?, ai_consent_at = coalesce(?, ai_consent_at), version = version + 1,
				    rewrite_count = rewrite_count + CASE WHEN ? THEN 1 ELSE 0 END, updated_at = now()
				WHERE id = ?
				""", style, clip(text.subject(), 200), text.content(), text.generator(), text.model(), text.promptVersion(),
				clip(text.notice(), 300), ts(consentAt), counted, id);
	}

	/**
	 * Sent through Gmail ({@code GMAIL}) or by the candidate from their own mail app ({@code MANUAL}), with the name of
	 * the CV file Lumio attached, if it did.
	 */
	public void sent(UUID id, String via, String cvFilename) {
		jdbc.update("""
				UPDATE outreach_drafts SET status = 'SENT', sent_at = now(), sent_via = ?, cv_filename = ?, error_code = NULL,
				    notice = NULL, status_changed_at = now(), updated_at = now()
				WHERE id = ?
				""", via, cvFilename, id);
	}

	/** Whether the candidate's CV goes with the email. */
	public void attachCv(UUID id, boolean attach) {
		jdbc.update("UPDATE outreach_drafts SET attach_cv = ?, updated_at = now() WHERE id = ?", attach, id);
	}

	/** Whether the candidate said the employer answered. */
	public void replied(UUID id, boolean replied) {
		jdbc.update("UPDATE outreach_drafts SET replied_at = CASE WHEN ? THEN coalesce(replied_at, now()) END, "
				+ "updated_at = now() WHERE id = ?", replied, id);
	}

	/** In the candidate's send queue. */
	public void sending(UUID id) {
		jdbc.update("""
				UPDATE outreach_drafts SET status = 'SENDING', error_code = NULL, notice = NULL, status_changed_at = now(),
				    updated_at = now() WHERE id = ?
				""", id);
	}

	/** Out of the send queue and ready again, with a code and a sentence when something went wrong. */
	public void unsent(UUID id, String errorCode, String notice) {
		jdbc.update("""
				UPDATE outreach_drafts SET status = 'READY', error_code = ?, notice = ?, status_changed_at = now(),
				    updated_at = now() WHERE id = ?
				""", errorCode, clip(notice, 300), id);
	}

	public void bounced(UUID id, String notice) {
		jdbc.update("UPDATE outreach_drafts SET bounced_at = now(), notice = ?, updated_at = now() WHERE id = ?",
				clip(notice, 300), id);
	}

	/** Whether this candidate reported an email to the address as bounced. */
	public boolean bouncedFor(UUID userId, String hash) {
		Boolean found = jdbc.queryForObject("""
				SELECT EXISTS (SELECT 1 FROM outreach_drafts WHERE user_id = ? AND recipient_hash = ? AND bounced_at IS NOT NULL)
				""", Boolean.class, userId, hash);
		return Boolean.TRUE.equals(found);
	}

	/** Candidates who reported an email to the address as bounced since then. */
	public int bounceReporters(String hash, Instant since) {
		Integer count = jdbc.queryForObject("""
				SELECT count(DISTINCT user_id) FROM outreach_drafts WHERE recipient_hash = ? AND bounced_at >= ?
				""", Integer.class, hash, Timestamp.from(since));
		return count == null ? 0 : count;
	}

	public void delete(UUID id) {
		jdbc.update("DELETE FROM outreach_drafts WHERE id = ?", id);
	}

	/**
	 * Removes an address that was suppressed from drafts. Unsent drafts that were ready (or waiting to be sent) wait
	 * for a new address, except follow-ups, which close because they only make sense to the first address; with
	 * {@code erase}, sent and closed drafts lose it too. Returns the drafts changed, as they are
	 * now. The caller takes queued sends to the address out of the queue.
	 */
	public List<Row> dropRecipient(String hash, boolean erase, String notice, String followUpNotice) {
		List<UUID> changed = jdbc.queryForList("""
				UPDATE outreach_drafts SET
				    status = CASE WHEN status IN ('READY', 'SENDING') AND follow_up_to IS NOT NULL THEN 'CLOSED'
				        WHEN status IN ('READY', 'SENDING') THEN 'NEEDS_USER' ELSE status END,
				    status_changed_at = CASE WHEN status IN ('READY', 'SENDING') THEN now() ELSE status_changed_at END,
				    notice = CASE WHEN status IN ('READY', 'SENDING') AND follow_up_to IS NOT NULL THEN ?
				        WHEN status IN ('READY', 'SENDING', 'NEEDS_USER') THEN ? ELSE notice END,
				    error_code = CASE WHEN status IN ('READY', 'SENDING', 'NEEDS_USER') THEN 'RECIPIENT_OPTED_OUT'
				        ELSE error_code END,
				    contact_id = NULL, recipient_email = NULL, recipient_hash = NULL, recipient_name = NULL, recipient_role = NULL,
				    recipient_source = NULL, recipient_source_url = NULL, recipient_confidence = NULL, updated_at = now()
				WHERE recipient_hash = ? AND (? OR status NOT IN ('SENT', 'CLOSED'))
				RETURNING id
				""", UUID.class, followUpNotice, notice, hash, erase);
		return changed.stream().map(this::find).flatMap(Optional::stream).toList();
	}

	/** Drafts in progress whose state hasn't moved since {@code before}. */
	public List<UUID> stalled(Instant before, int limit) {
		return jdbc.queryForList("""
				SELECT id FROM outreach_drafts WHERE status IN ('QUEUED', 'FINDING_CONTACT', 'DRAFTING')
				AND status_changed_at < ? ORDER BY status_changed_at LIMIT ?
				""", UUID.class, Timestamp.from(before), limit);
	}

	private static String clip(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max - 1).stripTrailing() + "…";
	}

	private static Timestamp ts(Instant value) {
		return value == null ? null : Timestamp.from(value);
	}

	private static Instant instant(ResultSet rs, int column) throws SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private static Row row(ResultSet rs, int n) throws SQLException {
		return new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4),
				rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
				rs.getString(11), rs.getString(12), rs.getString(13), instant(rs, 14), rs.getInt(15),
				rs.getObject(16, UUID.class), rs.getObject(17, UUID.class), rs.getObject(18, UUID.class), rs.getString(19),
				rs.getString(20), rs.getString(21), rs.getString(22), rs.getString(23), rs.getString(24), rs.getBigDecimal(25),
				rs.getString(26), rs.getString(27), rs.getInt(28), instant(rs, 29), instant(rs, 30), instant(rs, 31),
				instant(rs, 32), instant(rs, 33), rs.getString(34), instant(rs, 35), rs.getBoolean(36), rs.getString(37),
				rs.getObject(38, UUID.class), rs.getObject(39, Integer.class), instant(rs, 40), rs.getInt(41), instant(rs, 42),
				rs.getBoolean(43));
	}
}
