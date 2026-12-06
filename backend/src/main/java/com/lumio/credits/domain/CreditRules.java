package com.lumio.credits.domain;

import java.util.UUID;

/**
 * Rules of the credit ledger. The service applies them while it holds the account's row lock, so two
 * requests can never both spend the last credit.
 *
 * <p>A credit is held (reserved) while work runs, spent (committed) only when the work succeeds, and
 * handed back (released) when it fails or times out. Available credits are the balance minus what is held.
 */
public final class CreditRules {

	/** Credits granted once to every account on the free plan, unless configured otherwise. */
	public static final int FREE_PLAN_GRANT = 15;
	public static final String FREE_PLAN = "FREE";
	/** The largest single grant or top-up, a guard against typing mistakes. */
	public static final int MAX_GRANT = 10_000;
	public static final int MAX_KEY_LENGTH = 160;
	public static final int MAX_REASON_LENGTH = 80;

	private CreditRules() {
	}

	public static int available(int balance, int held) {
		return Math.max(0, balance - held);
	}

	public static boolean canReserve(int balance, int held) {
		return available(balance, held) >= 1;
	}

	/** The key that makes the free-plan grant happen at most once per account. */
	public static String freePlanGrantKey(UUID userId) {
		return "grant:free-plan:" + userId;
	}

	/** The key of the spend that settles a reservation, so a retried commit never charges twice. */
	public static String spendKey(UUID reservationId) {
		return "spend:" + reservationId;
	}

	public static String requireKey(String key) {
		if (key == null || key.isBlank() || key.length() > MAX_KEY_LENGTH) {
			throw new IllegalArgumentException("An idempotency key of 1 to " + MAX_KEY_LENGTH + " characters is required");
		}
		return key;
	}

	public static String requireReason(String reason) {
		if (reason == null || reason.isBlank() || reason.length() > MAX_REASON_LENGTH) {
			throw new IllegalArgumentException("A reason of 1 to " + MAX_REASON_LENGTH + " characters is required");
		}
		return reason.strip();
	}

	public static int requireGrant(int amount) {
		if (amount < 1 || amount > MAX_GRANT) {
			throw new IllegalArgumentException("A grant must be between 1 and " + MAX_GRANT + " credits");
		}
		return amount;
	}
}
