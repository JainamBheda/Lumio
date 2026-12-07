package com.lumio.gmail.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads and writes {@code gmail_connections}. Token columns hold sealed values only. */
@Repository
public class GmailConnectionStore {

	public record Row(UUID userId, String address, String scopes, String refreshSealed, String accessSealed,
			Instant accessExpiresAt, String keyId, String status, Instant connectedAt) {

		public boolean connected() {
			return "CONNECTED".equals(status);
		}
	}

	private final JdbcTemplate jdbc;

	public GmailConnectionStore(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Row> find(UUID userId) {
		return jdbc.query("""
				SELECT user_id, gmail_address, scopes, refresh_token_enc, access_token_enc, access_expires_at, key_id, status,
				       connected_at
				FROM gmail_connections WHERE user_id = ?
				""", GmailConnectionStore::row, userId).stream().findFirst();
	}

	/** A new grant replaces any earlier one. */
	public void save(UUID userId, String address, String scopes, String refreshSealed, String accessSealed,
			Instant accessExpiresAt, String keyId) {
		jdbc.update("""
				INSERT INTO gmail_connections (user_id, gmail_address, scopes, refresh_token_enc, access_token_enc,
				    access_expires_at, key_id)
				VALUES (?, ?, ?, ?, ?, ?, ?)
				ON CONFLICT (user_id) DO UPDATE SET gmail_address = EXCLUDED.gmail_address, scopes = EXCLUDED.scopes,
				    refresh_token_enc = EXCLUDED.refresh_token_enc, access_token_enc = EXCLUDED.access_token_enc,
				    access_expires_at = EXCLUDED.access_expires_at, key_id = EXCLUDED.key_id, status = 'CONNECTED',
				    connected_at = now(), updated_at = now()
				""", userId, address, scopes, refreshSealed, accessSealed, Timestamp.from(accessExpiresAt), keyId);
	}

	/** A fresh access token. Only for the grant it was refreshed from, so a reconnect in between is never overwritten. */
	public void access(UUID userId, String refreshSealed, String accessSealed, Instant expiresAt) {
		jdbc.update("""
				UPDATE gmail_connections SET access_token_enc = ?, access_expires_at = ?, updated_at = now()
				WHERE user_id = ? AND refresh_token_enc = ?
				""", accessSealed, Timestamp.from(expiresAt), userId, refreshSealed);
	}

	/** Both tokens sealed again with the current key. */
	public void reseal(UUID userId, String oldRefreshSealed, String refreshSealed, String accessSealed,
			Instant accessExpiresAt, String keyId) {
		jdbc.update("""
				UPDATE gmail_connections SET refresh_token_enc = ?, access_token_enc = ?, access_expires_at = ?, key_id = ?,
				    updated_at = now()
				WHERE user_id = ? AND refresh_token_enc = ?
				""", refreshSealed, accessSealed, Timestamp.from(accessExpiresAt), keyId, userId, oldRefreshSealed);
	}

	/** Google no longer accepts the grant: keep the address so the candidate sees which account to connect again. */
	public void needsReconnect(UUID userId, String refreshSealed) {
		jdbc.update("""
				UPDATE gmail_connections SET status = 'RECONNECT', access_token_enc = NULL, access_expires_at = NULL,
				    updated_at = now()
				WHERE user_id = ? AND refresh_token_enc = ?
				""", userId, refreshSealed);
	}

	public boolean delete(UUID userId) {
		return jdbc.update("DELETE FROM gmail_connections WHERE user_id = ?", userId) == 1;
	}

	private static Row row(ResultSet rs, int n) throws SQLException {
		Timestamp expires = rs.getTimestamp(6);
		return new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
				expires == null ? null : expires.toInstant(), rs.getString(7), rs.getString(8),
				rs.getTimestamp(9).toInstant());
	}
}
