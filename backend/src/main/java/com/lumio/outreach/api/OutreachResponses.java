package com.lumio.outreach.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OutreachResponses {

	private OutreachResponses() {
	}

	/**
	 * A draft. Styled emails carry a {@code status}, a {@code recipient} once one is known and the {@code footer} Lumio
	 * adds below the text when it is sent (an opt-out link for that address); other drafts are always READY.
	 * {@code notice} explains, in plain words, anything that didn't go to plan.
	 */
	public record Draft(UUID id, UUID jobId, String jobTitle, String company, String draftType, String style,
			String status, String group, String subject, String content, String footer, Recipient recipient, String generator,
			int version, Instant createdAt, Instant updatedAt, String aiModel, String promptVersion, String notice,
			String errorCode, int freeRewritesLeft, Instant readyAt, Instant sentAt) { }

	/** {@code source} is JOB_POSTING, COMPANY_SITE, OPERATOR or CANDIDATE; {@code confidence} is null for CANDIDATE. */
	public record Recipient(String email, String name, String role, String source, String sourceUrl,
			BigDecimal confidence) { }

	public record Queued(UUID jobId, UUID draftId) { }

	/** {@code reason} is ALREADY_DRAFTED, NO_CREDITS, UNAVAILABLE or LIMIT_REACHED. */
	public record Skipped(UUID jobId, String reason) { }

	public record Batch(UUID batchId, List<Queued> queued, List<Skipped> skipped) { }

	public record Style(String id, String label, int minWords, int maxWords) { }

	/** The candidate's saved style (null until they pick one) and every style on offer. */
	public record Styles(String chosen, List<Style> styles) { }
}
