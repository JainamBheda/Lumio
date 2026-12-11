package com.lumio.outreach.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Where a styled email is in its life. A credit is held while it is being prepared and spent once it is ready; it is
 * handed back if the work fails or the draft is removed first.
 */
public enum DraftStatus {
	/** Waiting for a worker. */
	QUEUED,
	/** Looking for a published hiring address. */
	FINDING_CONTACT,
	/** Writing the email. */
	DRAFTING,
	/** Written, with an address to send it to. */
	READY,
	/** Written, but the candidate must add an address first. */
	NEEDS_USER,
	/** The work stopped; the credit was handed back. */
	FAILED,
	/** The candidate clicked Send: waiting in their send queue or going out through Gmail. */
	SENDING,
	/** Sent, through Gmail or by the candidate from their own mail app. */
	SENT,
	/** The candidate set it aside. */
	CLOSED;

	private static final Map<DraftStatus, Set<DraftStatus>> NEXT = Map.of(
			QUEUED, EnumSet.of(FINDING_CONTACT, FAILED),
			FINDING_CONTACT, EnumSet.of(DRAFTING, FAILED),
			DRAFTING, EnumSet.of(READY, NEEDS_USER, FAILED),
			READY, EnumSet.of(SENDING, SENT, CLOSED, NEEDS_USER),
			NEEDS_USER, EnumSet.of(READY, CLOSED),
			FAILED, EnumSet.of(QUEUED, CLOSED),
			// Back to READY when cancelled, refused or when Lumio can't tell whether it went out.
			SENDING, EnumSet.of(SENT, READY, NEEDS_USER),
			SENT, EnumSet.noneOf(DraftStatus.class),
			CLOSED, EnumSet.noneOf(DraftStatus.class));

	/** A worker is (or will be) busy with it, and a credit is held for it. */
	public boolean inProgress() {
		return this == QUEUED || this == FINDING_CONTACT || this == DRAFTING;
	}

	/** The candidate can change the text, the address or the style. */
	public boolean editable() {
		return this == READY || this == NEEDS_USER;
	}

	public boolean canMoveTo(DraftStatus next) {
		return NEXT.get(this).contains(next);
	}

	/** The filter a draft appears under on the drafts page. */
	public String group() {
		return switch (this) {
			case QUEUED, FINDING_CONTACT, DRAFTING, SENDING -> "IN_PROGRESS";
			case READY -> "READY";
			case NEEDS_USER, FAILED -> "NEEDS_YOU";
			case SENT -> "SENT";
			case CLOSED -> "CLOSED";
		};
	}
}
