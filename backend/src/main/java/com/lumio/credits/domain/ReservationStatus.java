package com.lumio.credits.domain;

/** A held credit is either still held, spent, or handed back. Spent and handed back are final. */
public enum ReservationStatus {
	RESERVED, COMMITTED, RELEASED;

	public boolean settled() {
		return this != RESERVED;
	}
}
