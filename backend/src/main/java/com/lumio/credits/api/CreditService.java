package com.lumio.credits.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.credits.domain.CreditRules;
import com.lumio.credits.domain.ReservationStatus;
import com.lumio.credits.domain.TransactionKind;
import com.lumio.credits.infrastructure.CreditLedgerRepository;

/**
 * Credits for work that costs money: hold one when the work starts, spend it only when the work succeeds,
 * hand it back when the work fails or times out.
 *
 * <p>Every operation runs in one transaction that first locks the account row, so concurrent requests
 * are applied one at a time and the balance always equals the sum of the ledger. Every operation takes an
 * idempotency key or is keyed by the reservation, so a retry never charges twice. Calls made inside a
 * caller's transaction join it.
 */
@Service
public class CreditService {

	private static final Logger log = LoggerFactory.getLogger(CreditService.class);
	private static final int SWEEP_BATCH = 200;
	private static final int MAX_ACTIVITY = 50;

	/** Reservation and settlement states as plain text, so callers never import this module's domain. */
	public static final String HELD = ReservationStatus.RESERVED.name();
	public static final String SPENT = ReservationStatus.COMMITTED.name();
	public static final String RELEASED = ReservationStatus.RELEASED.name();

	public record Balance(String plan, int balance, int held, int available) { }

	/** {@code created} is false when the key had already been used; the original hold is returned. */
	public record Reservation(UUID id, String status, Instant expiresAt, boolean created) { }

	/** {@code changed} is false when the reservation was already settled; {@code status} is its final state. */
	public record Settlement(UUID reservationId, String status, boolean changed) { }

	public record Activity(Instant at, int delta, String kind, String reason) { }

	private final CreditLedgerRepository ledger;
	private final TransactionTemplate transaction;
	private final Clock clock;
	private final int freePlanGrant;
	private final Duration defaultHold;

	public CreditService(CreditLedgerRepository ledger, PlatformTransactionManager transactions, Clock clock,
			@Value("${lumio.credits.free-plan-grant:" + CreditRules.FREE_PLAN_GRANT + "}") int freePlanGrant,
			@Value("${lumio.credits.hold-minutes:30}") long holdMinutes) {
		this.ledger = ledger;
		this.transaction = new TransactionTemplate(transactions);
		this.clock = clock;
		this.freePlanGrant = Math.max(0, freePlanGrant);
		this.defaultHold = Duration.ofMinutes(Math.max(1, holdMinutes));
	}

	/** Creates the account with its free-plan grant on first use. */
	public Balance balance(UUID userId) {
		return transaction.execute(status -> {
			ensureAccount(userId);
			return read(userId);
		});
	}

	/**
	 * Across all accounts since a point in time: credits spent (positive), handed back, granted and topped up, how many
	 * spends there were, and the credits held right now.
	 */
	public record Totals(long spent, long spends, long refunded, long granted, long toppedUp, long adjusted, long heldNow) { }

	public Totals totals(Instant since) {
		var byKind = ledger.totalsByKind(since);
		java.util.function.ToLongFunction<TransactionKind> sum = kind -> byKind.getOrDefault(kind.name(),
				new CreditLedgerRepository.KindTotal(0, 0)).delta();
		return new Totals(-sum.applyAsLong(TransactionKind.SPEND),
				byKind.getOrDefault(TransactionKind.SPEND.name(), new CreditLedgerRepository.KindTotal(0, 0)).count(),
				sum.applyAsLong(TransactionKind.REFUND), sum.applyAsLong(TransactionKind.GRANT),
				sum.applyAsLong(TransactionKind.TOPUP), sum.applyAsLong(TransactionKind.ADJUST), ledger.heldEverywhere());
	}

	public List<Activity> recentActivity(UUID userId, int limit) {
		return ledger.recentTransactions(userId, Math.max(1, Math.min(MAX_ACTIVITY, limit))).stream()
				.map(row -> new Activity(row.createdAt(), row.delta(), row.kind().name(), row.reason())).toList();
	}

	/** Adds credits once per key. The hook for plans and support adjustments. */
	public Balance grant(UUID userId, int amount, String reason, String idempotencyKey) {
		return add(userId, TransactionKind.GRANT, amount, reason, idempotencyKey);
	}

	/** Adds purchased credits once per payment reference. */
	public Balance topUp(UUID userId, int amount, String paymentReference) {
		return add(userId, TransactionKind.TOPUP, amount, "Top-up", "topup:" + paymentReference);
	}

	public Reservation reserve(UUID userId, UUID draftId, String reason, String idempotencyKey) {
		return reserve(userId, draftId, reason, idempotencyKey, defaultHold);
	}

	/**
	 * Holds one credit, or throws {@code INSUFFICIENT_CREDITS} (HTTP 402) when none is available. Reusing a key
	 * returns the original hold in whatever state it is now, without holding another credit.
	 */
	public Reservation reserve(UUID userId, UUID draftId, String reason, String idempotencyKey, Duration hold) {
		String key = CreditRules.requireKey(idempotencyKey);
		String why = CreditRules.requireReason(reason);
		return transaction.execute(status -> {
			ensureAccount(userId);
			CreditLedgerRepository.AccountRow account = ledger.lockAccount(userId).orElseThrow();
			var existing = ledger.findReservationByKey(key);
			if (existing.isPresent()) {
				if (!existing.get().userId().equals(userId)) throw new IllegalArgumentException("Key belongs to another account");
				return new Reservation(existing.get().id(), existing.get().status().name(), existing.get().expiresAt(), false);
			}
			if (!CreditRules.canReserve(account.balance(), ledger.heldCredits(userId))) throw insufficient();
			UUID id = UUID.randomUUID();
			Instant expires = clock.instant().plus(hold);
			ledger.insertReservation(id, userId, draftId, why, key, expires);
			return new Reservation(id, HELD, expires, true);
		});
	}

	/** Spends a held credit. Committing twice spends once; a released hold stays released. */
	public Settlement commit(UUID reservationId) {
		return transaction.execute(status -> {
			var locked = lockForSettlement(reservationId);
			if (locked.status().settled()) return new Settlement(reservationId, locked.status().name(), false);
			ledger.settleReservation(reservationId, ReservationStatus.COMMITTED, null, clock.instant());
			if (ledger.insertTransaction(locked.userId(), -1, TransactionKind.SPEND, locked.reason(), locked.draftId(),
					reservationId, CreditRules.spendKey(reservationId))) {
				ledger.addToBalance(locked.userId(), -1);
			}
			log.info("Credit spent (reservationId={}, reason={})", reservationId, locked.reason());
			return new Settlement(reservationId, SPENT, true);
		});
	}

	/** Hands a held credit back. Releasing a spent credit changes nothing. */
	public Settlement release(UUID reservationId, String why) {
		String releaseReason = why == null || why.isBlank() ? "RELEASED" : why.strip();
		String stored = releaseReason.length() > 40 ? releaseReason.substring(0, 40) : releaseReason;
		return transaction.execute(status -> {
			var locked = lockForSettlement(reservationId);
			if (locked.status().settled()) return new Settlement(reservationId, locked.status().name(), false);
			ledger.settleReservation(reservationId, ReservationStatus.RELEASED, stored, clock.instant());
			log.info("Credit hold released (reservationId={}, why={})", reservationId, stored);
			return new Settlement(reservationId, RELEASED, true);
		});
	}

	/** Keeps a hold alive for long-running work. False when it is no longer held. */
	public boolean extend(UUID reservationId, Duration hold) {
		return Boolean.TRUE.equals(transaction.execute(status -> {
			var found = ledger.findReservation(reservationId);
			if (found.isEmpty() || found.get().status().settled()) return false;
			ledger.extendReservation(reservationId, clock.instant().plus(hold));
			return true;
		}));
	}

	/** Holds whose work never finished, for example after a crash, are handed back. */
	@Scheduled(fixedDelayString = "${lumio.credits.sweep-delay-ms:60000}",
			initialDelayString = "${lumio.credits.sweep-delay-ms:60000}")
	public void releaseExpired() {
		try {
			for (UUID id : ledger.expiredReservations(clock.instant(), SWEEP_BATCH)) release(id, "EXPIRED");
		}
		catch (RuntimeException exception) {
			log.error("Credit hold sweep failed ({})", exception.getClass().getName());
		}
	}

	private Balance add(UUID userId, TransactionKind kind, int amount, String reason, String idempotencyKey) {
		int credits = CreditRules.requireGrant(amount);
		String key = CreditRules.requireKey(idempotencyKey);
		String why = CreditRules.requireReason(reason);
		return transaction.execute(status -> {
			ensureAccount(userId);
			ledger.lockAccount(userId).orElseThrow();
			if (ledger.insertTransaction(userId, credits, kind, why, null, null, key)) ledger.addToBalance(userId, credits);
			return read(userId);
		});
	}

	/** Account lock first, then the reservation, the same order as {@link #reserve}. */
	private CreditLedgerRepository.ReservationRow lockForSettlement(UUID reservationId) {
		var found = ledger.findReservation(reservationId).orElseThrow(() -> new ApiException(404, ErrorCodes.NOT_FOUND,
				"Not found", "The credit hold is unavailable."));
		ledger.lockAccount(found.userId()).orElseThrow();
		return ledger.lockReservation(reservationId).orElseThrow();
	}

	private void ensureAccount(UUID userId) {
		ledger.createAccountIfMissing(userId, CreditRules.FREE_PLAN);
		if (freePlanGrant == 0) return;
		ledger.lockAccount(userId).orElseThrow();
		if (ledger.insertTransaction(userId, freePlanGrant, TransactionKind.GRANT, "Free plan", null, null,
				CreditRules.freePlanGrantKey(userId))) {
			ledger.addToBalance(userId, freePlanGrant);
		}
	}

	private Balance read(UUID userId) {
		var account = ledger.findAccount(userId).orElseThrow();
		int held = ledger.heldCredits(userId);
		return new Balance(account.plan(), account.balance(), held, CreditRules.available(account.balance(), held));
	}

	private static ApiException insufficient() {
		return new ApiException(402, ErrorCodes.INSUFFICIENT_CREDITS, "No credits left",
				"You have no credits left. Get more credits to draft more emails.");
	}
}
