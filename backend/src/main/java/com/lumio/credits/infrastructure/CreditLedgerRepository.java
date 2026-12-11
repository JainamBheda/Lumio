package com.lumio.credits.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.lumio.credits.domain.ReservationStatus;
import com.lumio.credits.domain.TransactionKind;

/**
 * SQL for accounts, ledger rows and reservations. Callers lock the account row with
 * {@link #lockAccount} before changing anything for that account.
 */
@Repository
public class CreditLedgerRepository {

	public record AccountRow(UUID userId, String plan, int balance) { }

	public record ReservationRow(UUID id, UUID userId, UUID draftId, String reason, ReservationStatus status,
			Instant expiresAt, Instant createdAt, Instant settledAt, String releaseReason) { }

	public record TransactionRow(UUID id, int delta, TransactionKind kind, String reason, UUID draftId,
			Instant createdAt) { }

	private static final String RESERVATION_COLUMNS =
			"id, user_id, draft_id, reason, status, expires_at, created_at, settled_at, release_reason";

	private final JdbcTemplate jdbc;

	public CreditLedgerRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** True when this call created the account. */
	public boolean createAccountIfMissing(UUID userId, String plan) {
		return jdbc.update("INSERT INTO credit_accounts(user_id, plan, balance) VALUES (?, ?, 0) "
				+ "ON CONFLICT (user_id) DO NOTHING", userId, plan) == 1;
	}

	public Optional<AccountRow> lockAccount(UUID userId) {
		return jdbc.query("SELECT user_id, plan, balance FROM credit_accounts WHERE user_id = ? FOR UPDATE",
				CreditLedgerRepository::account, userId).stream().findFirst();
	}

	public Optional<AccountRow> findAccount(UUID userId) {
		return jdbc.query("SELECT user_id, plan, balance FROM credit_accounts WHERE user_id = ?",
				CreditLedgerRepository::account, userId).stream().findFirst();
	}

	public record KindTotal(long count, long delta) { }

	/** Ledger rows since a point in time, across all accounts, by kind. */
	public java.util.Map<String, KindTotal> totalsByKind(Instant since) {
		java.util.Map<String, KindTotal> totals = new java.util.HashMap<>();
		jdbc.query("SELECT kind, count(*), coalesce(sum(delta), 0) FROM credit_transactions WHERE created_at >= ? GROUP BY kind",
				(org.springframework.jdbc.core.RowCallbackHandler) rs -> totals.put(rs.getString(1),
						new KindTotal(rs.getLong(2), rs.getLong(3))), Timestamp.from(since));
		return totals;
	}

	/** Credits held right now across all accounts. */
	public long heldEverywhere() {
		Long held = jdbc.queryForObject("SELECT count(*) FROM credit_reservations WHERE status = 'RESERVED'", Long.class);
		return held == null ? 0 : held;
	}

	public int heldCredits(UUID userId) {
		Integer held = jdbc.queryForObject(
				"SELECT count(*) FROM credit_reservations WHERE user_id = ? AND status = 'RESERVED'", Integer.class, userId);
		return held == null ? 0 : held;
	}

	/** False when a row with this idempotency key already exists, in which case nothing changed. */
	public boolean insertTransaction(UUID userId, int delta, TransactionKind kind, String reason, UUID draftId,
			UUID reservationId, String idempotencyKey) {
		return jdbc.update("""
				INSERT INTO credit_transactions(id, user_id, delta, kind, reason, draft_id, reservation_id, idempotency_key)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (idempotency_key) DO NOTHING
				""", UUID.randomUUID(), userId, delta, kind.name(), reason, draftId, reservationId, idempotencyKey) == 1;
	}

	public void addToBalance(UUID userId, int delta) {
		jdbc.update("UPDATE credit_accounts SET balance = balance + ? WHERE user_id = ?", delta, userId);
	}

	public Optional<ReservationRow> findReservationByKey(String idempotencyKey) {
		return jdbc.query("SELECT " + RESERVATION_COLUMNS + " FROM credit_reservations WHERE idempotency_key = ?",
				CreditLedgerRepository::reservation, idempotencyKey).stream().findFirst();
	}

	public Optional<ReservationRow> findReservation(UUID id) {
		return jdbc.query("SELECT " + RESERVATION_COLUMNS + " FROM credit_reservations WHERE id = ?",
				CreditLedgerRepository::reservation, id).stream().findFirst();
	}

	public Optional<ReservationRow> lockReservation(UUID id) {
		return jdbc.query("SELECT " + RESERVATION_COLUMNS + " FROM credit_reservations WHERE id = ? FOR UPDATE",
				CreditLedgerRepository::reservation, id).stream().findFirst();
	}

	public void insertReservation(UUID id, UUID userId, UUID draftId, String reason, String idempotencyKey,
			Instant expiresAt) {
		jdbc.update("""
				INSERT INTO credit_reservations(id, user_id, draft_id, reason, idempotency_key, status, expires_at)
				VALUES (?, ?, ?, ?, ?, 'RESERVED', ?)
				""", id, userId, draftId, reason, idempotencyKey, Timestamp.from(expiresAt));
	}

	public void settleReservation(UUID id, ReservationStatus status, String releaseReason, Instant now) {
		jdbc.update("UPDATE credit_reservations SET status = ?, release_reason = ?, settled_at = ? WHERE id = ?",
				status.name(), releaseReason, Timestamp.from(now), id);
	}

	public void extendReservation(UUID id, Instant expiresAt) {
		jdbc.update("UPDATE credit_reservations SET expires_at = ? WHERE id = ? AND status = 'RESERVED'",
				Timestamp.from(expiresAt), id);
	}

	public List<UUID> expiredReservations(Instant now, int limit) {
		return jdbc.query("SELECT id FROM credit_reservations WHERE status = 'RESERVED' AND expires_at <= ? "
				+ "ORDER BY expires_at LIMIT ?", (rs, n) -> rs.getObject(1, UUID.class), Timestamp.from(now), limit);
	}

	public List<TransactionRow> recentTransactions(UUID userId, int limit) {
		return jdbc.query("""
				SELECT id, delta, kind, reason, draft_id, created_at FROM credit_transactions
				WHERE user_id = ? ORDER BY created_at DESC, id LIMIT ?
				""", (rs, n) -> new TransactionRow(rs.getObject(1, UUID.class), rs.getInt(2),
				TransactionKind.valueOf(rs.getString(3)), rs.getString(4), rs.getObject(5, UUID.class),
				rs.getTimestamp(6).toInstant()), userId, limit);
	}

	/** The sum of every ledger row, which must equal the stored balance. */
	public int ledgerSum(UUID userId) {
		Integer sum = jdbc.queryForObject("SELECT coalesce(sum(delta), 0) FROM credit_transactions WHERE user_id = ?",
				Integer.class, userId);
		return sum == null ? 0 : sum;
	}

	private static AccountRow account(ResultSet rs, int row) throws SQLException {
		return new AccountRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3));
	}

	private static ReservationRow reservation(ResultSet rs, int row) throws SQLException {
		Timestamp settled = rs.getTimestamp(8);
		return new ReservationRow(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
				rs.getString(4), ReservationStatus.valueOf(rs.getString(5)), rs.getTimestamp(6).toInstant(),
				rs.getTimestamp(7).toInstant(), settled == null ? null : settled.toInstant(), rs.getString(9));
	}
}
