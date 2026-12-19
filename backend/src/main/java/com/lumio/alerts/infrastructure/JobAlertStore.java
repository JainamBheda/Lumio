package com.lumio.alerts.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.lumio.alerts.domain.AlertSchedule.Frequency;

/** Alert settings, when each candidate's next email is due, and what has been sent. */
@Repository
public class JobAlertStore {

	private static final String SELECT = "SELECT frequency, stop_token, next_at, searched_at, sent_at, failures "
			+ "FROM job_alerts WHERE user_id = ?";

	private final JdbcTemplate jdbc;

	public JobAlertStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** {@code searchedAt} is when the last email was prepared, {@code sentAt} when one last had anything in it. */
	public record Alert(Frequency frequency, String stopToken, Instant nextAt, Instant searchedAt, Instant sentAt,
			int failures) { }

	public Optional<Alert> find(UUID user) {
		return jdbc.query(SELECT, JobAlertStore::alert, user).stream().findFirst();
	}

	/** The stop token of an earlier choice is kept, so links in emails already sent go on working. */
	public void save(UUID user, Frequency frequency, String newToken, Instant nextAt) {
		jdbc.update("INSERT INTO job_alerts(user_id, frequency, stop_token, next_at) VALUES (?,?,?,?) "
				+ "ON CONFLICT (user_id) DO UPDATE SET frequency = excluded.frequency, next_at = excluded.next_at, "
				+ "failures = 0, updated_at = now()", user, frequency.name(), newToken, time(nextAt));
	}

	/** False for a token that was never issued. Stopping alerts that are off already is a success. */
	public boolean stop(String token) {
		return jdbc.update("UPDATE job_alerts SET frequency = 'OFF', next_at = NULL, failures = 0, updated_at = now() "
				+ "WHERE stop_token = ?", token) == 1;
	}

	public List<UUID> due(Instant now, int limit) {
		return jdbc.query("SELECT user_id FROM job_alerts WHERE next_at <= ? ORDER BY next_at LIMIT ?",
				(rs, row) -> rs.getObject(1, UUID.class), time(now), limit);
	}

	/** The alert if it is due, locked until the transaction ends, so two workers never prepare the same email. */
	public Optional<Alert> lockDue(UUID user, Instant now) {
		return jdbc.query(SELECT + " AND next_at <= ? FOR UPDATE", JobAlertStore::alert, user, time(now)).stream()
				.findFirst();
	}

	public Optional<Alert> lock(UUID user) {
		return jdbc.query(SELECT + " FOR UPDATE", JobAlertStore::alert, user).stream().findFirst();
	}

	public void schedule(UUID user, Instant nextAt, Instant searchedAt, Instant sentAt, int failures) {
		jdbc.update("UPDATE job_alerts SET next_at = ?, searched_at = ?, sent_at = ?, failures = ? WHERE user_id = ?",
				time(nextAt), time(searchedAt), time(sentAt), failures, user);
	}

	public Set<UUID> sent(UUID user) {
		return Set.copyOf(jdbc.query("SELECT job_id FROM job_alert_items WHERE user_id = ?",
				(rs, row) -> rs.getObject(1, UUID.class), user));
	}

	public void record(UUID user, List<UUID> jobs, Instant at) {
		jdbc.batchUpdate("INSERT INTO job_alert_items(user_id, job_id, sent_at) VALUES (?,?,?) ON CONFLICT DO NOTHING",
				jobs.stream().map(job -> new Object[] {user, job, time(at)}).toList());
	}

	public void forget(UUID user, List<UUID> jobs) {
		jdbc.batchUpdate("DELETE FROM job_alert_items WHERE user_id = ? AND job_id = ?",
				jobs.stream().map(job -> new Object[] {user, job}).toList());
	}

	public void deleteItemsBefore(Instant before) {
		jdbc.update("DELETE FROM job_alert_items WHERE sent_at < ?", time(before));
	}

	private static Alert alert(ResultSet rs, int row) throws SQLException {
		return new Alert(Frequency.valueOf(rs.getString(1)), rs.getString(2), instant(rs, 3), instant(rs, 4),
				instant(rs, 5), rs.getInt(6));
	}

	private static Timestamp time(Instant value) {
		return value == null ? null : Timestamp.from(value);
	}

	private static Instant instant(ResultSet rs, int column) throws SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}
}
