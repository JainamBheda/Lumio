package com.lumio.credits.domain;

/** Why a balance changed. Grants and top-ups add, spends take away, refunds and adjustments either way. */
public enum TransactionKind {
	GRANT, SPEND, REFUND, TOPUP, ADJUST
}
