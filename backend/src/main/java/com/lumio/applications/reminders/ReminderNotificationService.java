package com.lumio.applications.reminders;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** In-app notices for due reminders. Nothing is ever emailed or sent to a recruiter. */
@Service
public class ReminderNotificationService {

	private final JdbcTemplate jdbc;
	private final AccountIdentityService identity;
	private final Clock clock;

	public ReminderNotificationService(JdbcTemplate jdbc, AccountIdentityService identity, Clock authClock) {
		this.jdbc = jdbc;
		this.identity = identity;
		this.clock = authClock;
	}

	/**
	 * Creates the notices that are now due. The unique (reminder, due time) pair
	 * makes this safe to repeat and to run on several instances.
	 */
	@Scheduled(fixedDelayString = "${lumio.reminders.notify-delay-ms:60000}",
			initialDelayString = "${lumio.reminders.notify-initial-delay-ms:10000}")
	public int deliverDue() {
		Timestamp now = Timestamp.from(clock.instant());
		return jdbc.update("""
				INSERT INTO reminder_notifications(user_id, reminder_id, due_at, created_at)
				SELECT r.user_id, r.id, coalesce(r.snoozed_until, r.due_at), ?
				FROM application_reminders r
				LEFT JOIN reminder_preferences p ON p.user_id = r.user_id
				WHERE r.status <> 'COMPLETED' AND coalesce(r.snoozed_until, r.due_at) <= ?
				  AND coalesce(p.in_app_enabled, true)
				ON CONFLICT (reminder_id, due_at) DO NOTHING
				""", now, now);
	}

	/** Unread notices that still apply: not completed, and not snoozed to a later time. */
	@Transactional(readOnly = true)
	public List<Notice> unread(String email) {
		return jdbc.query("""
				SELECT n.id, n.reminder_id, r.application_id, r.note, r.timezone, n.due_at
				FROM reminder_notifications n
				JOIN application_reminders r ON r.id = n.reminder_id
				WHERE n.user_id = ? AND n.read_at IS NULL AND r.status <> 'COMPLETED'
				  AND n.due_at = coalesce(r.snoozed_until, r.due_at)
				ORDER BY n.due_at DESC LIMIT 50
				""", (rs, row) -> new Notice(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
				rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getTimestamp(6).toInstant()),
				identity.requireUserId(email));
	}

	@Transactional
	public void markRead(String email, UUID id) {
		int updated = jdbc.update("UPDATE reminder_notifications SET read_at=coalesce(read_at, ?) WHERE id=? AND user_id=?",
				Timestamp.from(clock.instant()), id, identity.requireUserId(email));
		if (updated == 0) {
			throw new ApiException(404, ErrorCodes.NOT_FOUND, "Notification not found", "The notification is unavailable.");
		}
	}

	@Transactional(readOnly = true)
	public Preferences preferences(String email) {
		List<Boolean> enabled = jdbc.queryForList("SELECT in_app_enabled FROM reminder_preferences WHERE user_id=?",
				Boolean.class, identity.requireUserId(email));
		return new Preferences(enabled.isEmpty() || enabled.get(0));
	}

	@Transactional
	public Preferences save(String email, Preferences preferences) {
		jdbc.update("""
				INSERT INTO reminder_preferences(user_id, in_app_enabled, updated_at) VALUES (?, ?, ?)
				ON CONFLICT (user_id) DO UPDATE SET in_app_enabled = excluded.in_app_enabled, updated_at = excluded.updated_at
				""", identity.requireUserId(email), preferences.inAppEnabled(), Timestamp.from(clock.instant()));
		return preferences;
	}

	public record Notice(UUID id, UUID reminderId, UUID applicationId, String note, String timezone, Instant dueAt) { }

	public record Preferences(boolean inAppEnabled) { }
}
