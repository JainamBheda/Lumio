package com.lumio.outreach.infrastructure;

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
 * Reads and writes {@code email_sends} and {@code email_send_queues}. A send is claimed (SENDING) in its own committed
 * transaction before Gmail is called, so a crash between the two leaves a claim that is never sent again on its own.
 */
@Repository
public class SendStore {

	/** {@code cvObjectKey} is the stored CV file that goes with the email, or null when none does. */
	public record Send(UUID id, UUID userId, UUID draftId, String recipientHash, String status, Instant queuedAt,
			Instant attemptedAt, String cvObjectKey) { }

	/** An email in a conversation: its Gmail thread and its Message-ID header, each null when Lumio doesn't know it. */
	public record Sent(String threadId, String messageIdHeader) { }

	public record Queue(UUID userId, Instant pausedAt, String pauseCode, Instant nextAt) {

		public boolean paused() {
			return pausedAt != null;
		}
	}

	private static final String SEND_COLUMNS = "id, user_id, draft_id, recipient_hash, status, queued_at, attempted_at, "
			+ "cv_object_key";

	private final JdbcTemplate jdbc;

	public SendStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public void queue(UUID id, UUID userId, UUID draftId, String recipientHash, String cvObjectKey) {
		jdbc.update("INSERT INTO email_sends (id, user_id, draft_id, recipient_hash, cv_object_key) VALUES (?, ?, ?, ?, ?)", id,
				userId, draftId, recipientHash, cvObjectKey);
	}

	/** What Lumio sent of a conversation: the first email and its follow-ups, oldest first. */
	public List<Sent> conversation(UUID firstDraftId) {
		return jdbc.query("""
				SELECT s.gmail_thread_id, s.message_id_header
				FROM email_sends s JOIN outreach_drafts d ON d.id = s.draft_id
				WHERE s.status = 'SENT' AND (d.id = ? OR d.follow_up_to = ?) ORDER BY s.finished_at, s.seq
				""", (rs, n) -> new Sent(rs.getString(1), rs.getString(2)), firstDraftId, firstDraftId);
	}

	/** The candidate's queue row, created on first use, locked for the rest of the transaction. */
	public Queue lockQueue(UUID userId) {
		jdbc.update("INSERT INTO email_send_queues (user_id) VALUES (?) ON CONFLICT (user_id) DO NOTHING", userId);
		return jdbc.queryForObject("SELECT user_id, paused_at, pause_code, next_at FROM email_send_queues WHERE user_id = ? "
				+ "FOR UPDATE", SendStore::queue, userId);
	}

	public Optional<Queue> queue(UUID userId) {
		return jdbc.query("SELECT user_id, paused_at, pause_code, next_at FROM email_send_queues WHERE user_id = ?",
				SendStore::queue, userId).stream().findFirst();
	}

	public void pause(UUID userId, String code) {
		jdbc.update("UPDATE email_send_queues SET paused_at = now(), pause_code = ?, updated_at = now() WHERE user_id = ?",
				code, userId);
	}

	public void resume(UUID userId) {
		jdbc.update("UPDATE email_send_queues SET paused_at = NULL, pause_code = NULL, updated_at = now() WHERE user_id = ?",
				userId);
	}

	public void nextAt(UUID userId, Instant at) {
		jdbc.update("UPDATE email_send_queues SET next_at = ?, updated_at = now() WHERE user_id = ?", ts(at), userId);
	}

	/** Waiting sends, oldest first; those chosen together go in the order they were chosen. */
	public List<Send> queued(UUID userId) {
		return jdbc.query("SELECT " + SEND_COLUMNS + " FROM email_sends WHERE user_id = ? AND status = 'QUEUED' "
				+ "ORDER BY queued_at, seq", SendStore::send, userId);
	}

	public int queuedCount(UUID userId) {
		Integer count = jdbc.queryForObject("SELECT count(*) FROM email_sends WHERE user_id = ? AND status = 'QUEUED'",
				Integer.class, userId);
		return count == null ? 0 : count;
	}

	/** Claims that never got an answer: a run stopped between claiming and recording what Gmail said. */
	public List<Send> claimed(UUID userId) {
		return jdbc.query("SELECT " + SEND_COLUMNS + " FROM email_sends WHERE user_id = ? AND status = 'SENDING'",
				SendStore::send, userId);
	}

	/** The open (waiting or under way) send for a draft, locked. */
	public Optional<Send> lockOpenFor(UUID draftId) {
		return jdbc.query("SELECT " + SEND_COLUMNS + " FROM email_sends WHERE draft_id = ? AND status IN ('QUEUED', 'SENDING') "
				+ "FOR UPDATE", SendStore::send, draftId).stream().findFirst();
	}

	public Optional<Send> lock(UUID id) {
		return jdbc.query("SELECT " + SEND_COLUMNS + " FROM email_sends WHERE id = ? FOR UPDATE", SendStore::send, id)
				.stream().findFirst();
	}

	/** This candidate's send attempts since then (sent, under way or unknown). */
	public List<Instant> attemptsSince(UUID userId, Instant since) {
		return jdbc.queryForList("SELECT attempted_at FROM email_sends WHERE user_id = ? AND attempted_at >= ? "
				+ "AND status IN ('SENDING', 'SENT', 'UNKNOWN')", Timestamp.class, userId, ts(since))
				.stream().map(Timestamp::toInstant).toList();
	}

	/** Emails to the address from every candidate since then, not counting {@code except}. */
	public int toRecipientSince(String hash, Instant since, UUID except) {
		Integer count = jdbc.queryForObject("SELECT count(*) FROM email_sends WHERE recipient_hash = ? AND attempted_at >= ? "
				+ "AND status IN ('SENDING', 'SENT', 'UNKNOWN') AND id <> ?", Integer.class, hash, ts(since),
				except == null ? new UUID(0, 0) : except);
		return count == null ? 0 : count;
	}

	public void claim(UUID id, String messageIdHeader) {
		jdbc.update("UPDATE email_sends SET status = 'SENDING', attempted_at = now(), message_id_header = ? WHERE id = ? "
				+ "AND status = 'QUEUED'", messageIdHeader, id);
	}

	public void sent(UUID id, String messageId, String threadId) {
		jdbc.update("""
				UPDATE email_sends SET status = 'SENT', finished_at = now(), gmail_message_id = ?, gmail_thread_id = ?,
				    error_code = NULL
				WHERE id = ?
				""", messageId, threadId, id);
	}

	/** Gmail certainly didn't send it: back in the queue, not counted against any limit. */
	public void unclaim(UUID id, String errorCode) {
		jdbc.update("UPDATE email_sends SET status = 'QUEUED', attempted_at = NULL, error_code = ? WHERE id = ?", errorCode, id);
	}

	/** Lumio can't tell whether Gmail sent it. Counted against the limits; never sent again on its own. */
	public void unknown(UUID id, String errorCode) {
		jdbc.update("UPDATE email_sends SET status = 'UNKNOWN', finished_at = now(), error_code = ? WHERE id = ?", errorCode, id);
	}

	public void cancel(UUID id, String errorCode) {
		jdbc.update("UPDATE email_sends SET status = 'CANCELLED', finished_at = now(), error_code = ? WHERE id = ? "
				+ "AND status IN ('QUEUED', 'SENDING')", errorCode, id);
	}

	/** Takes waiting sends to a suppressed address out of every queue; returns the candidates affected. */
	public List<UUID> cancelQueuedTo(String hash, String errorCode) {
		return jdbc.queryForList("UPDATE email_sends SET status = 'CANCELLED', finished_at = now(), error_code = ? "
				+ "WHERE recipient_hash = ? AND status = 'QUEUED' RETURNING user_id", UUID.class, errorCode, hash)
				.stream().distinct().toList();
	}

	/** Candidates with waiting sends whose queue is due and not paused, for the sweep. */
	public List<UUID> due(Instant now, int limit) {
		return jdbc.queryForList("""
				SELECT DISTINCT s.user_id FROM email_sends s LEFT JOIN email_send_queues q ON q.user_id = s.user_id
				WHERE s.status = 'QUEUED' AND q.paused_at IS NULL AND (q.next_at IS NULL OR q.next_at <= ?)
				LIMIT ?
				""", UUID.class, ts(now), limit);
	}

	private static Timestamp ts(Instant value) {
		return value == null ? null : Timestamp.from(value);
	}

	private static Instant instant(ResultSet rs, int column) throws SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private static Queue queue(ResultSet rs, int n) throws SQLException {
		return new Queue(rs.getObject(1, UUID.class), instant(rs, 2), rs.getString(3), instant(rs, 4));
	}

	private static Send send(ResultSet rs, int n) throws SQLException {
		return new Send(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4),
				rs.getString(5), instant(rs, 6), instant(rs, 7), rs.getString(8));
	}
}
