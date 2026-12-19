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
	 * {@code notice} explains, in plain words, anything that didn't go to plan. {@code sentVia} is GMAIL or MANUAL
	 * (the candidate's own mail app) once sent; {@code bouncedAt} is when the candidate reported a bounce.
	 *
	 * <p>{@code attachCv} says the candidate's CV goes with it when Gmail sends it, and {@code cvFilename} names the file
	 * that did. A follow-up carries {@code followUpTo} (the email it follows up) and {@code followUpNumber}. A sent email
	 * carries {@code followUpsSent}, {@code followUpFrom} (when the next follow-up may be written, null when none may)
	 * and {@code repliedAt} (when the candidate said the employer answered).
	 */
	public record Draft(UUID id, UUID jobId, String jobTitle, String company, String draftType, String style,
			String status, String group, String subject, String content, String footer, Recipient recipient, String generator,
			int version, Instant createdAt, Instant updatedAt, String aiModel, String promptVersion, String notice,
			String errorCode, int freeRewritesLeft, Instant readyAt, Instant sentAt, String sentVia, Instant bouncedAt,
			boolean attachCv, String cvFilename, UUID followUpTo, Integer followUpNumber, int followUpsSent,
			Instant followUpFrom, Instant repliedAt) { }

	/** {@code source} is JOB_POSTING, COMPANY_SITE, OPERATOR or CANDIDATE; {@code confidence} is null for CANDIDATE. */
	public record Recipient(String email, String name, String role, String source, String sourceUrl,
			BigDecimal confidence) { }

	public record Queued(UUID jobId, UUID draftId) { }

	/**
	 * {@code reason} is ALREADY_DRAFTED, NO_CREDITS, UNAVAILABLE or LIMIT_REACHED. {@code draftId} is the email the
	 * listing already has, for ALREADY_DRAFTED.
	 */
	public record Skipped(UUID jobId, String reason, UUID draftId) {

		public Skipped(UUID jobId, String reason) {
			this(jobId, reason, null);
		}
	}

	/** A listing the candidate already has a styled email for. */
	public record DraftedJob(UUID jobId, UUID draftId, String status) { }

	public record Batch(UUID batchId, List<Queued> queued, List<Skipped> skipped) { }

	public record Style(String id, String label, int minWords, int maxWords) { }

	/** The candidate's saved style (null until they pick one) and every style on offer. */
	public record Styles(String chosen, List<Style> styles) { }

	/**
	 * The candidate's send queue. {@code gmail} is OFF (sending switched off for this deployment), NOT_CONNECTED,
	 * RECONNECT or CONNECTED. {@code pauseCode} is set while paused after a problem, with {@code pauseText} for the candidate.
	 * {@code nextAt} is the earliest time the next email may go out. {@code cv} is the file that goes with emails that
	 * carry the candidate's CV, or null when they have none on file.
	 */
	public record SendQueue(String gmail, String fromAddress, int queued, int sentToday, int dailyLimit, boolean paused,
			String pauseCode, String pauseText, Instant nextAt, Cv cv) { }

	/** {@code tooLarge} means Lumio can't attach it. */
	public record Cv(String filename, boolean tooLarge) { }

	/** {@code reason} is NOT_READY, OPTED_OUT, BOUNCED, RECIPIENT_LIMIT, CV_MISSING or CV_TOO_LARGE. */
	public record SendSkipped(UUID draftId, String reason) { }

	public record Sends(List<UUID> queued, List<SendSkipped> skipped, SendQueue queue) { }
}
