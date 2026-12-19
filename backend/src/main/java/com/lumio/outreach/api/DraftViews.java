package com.lumio.outreach.api;

import java.time.Duration;
import java.time.Instant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.contacts.api.OptOutService;
import com.lumio.outreach.domain.DraftStatus;
import com.lumio.outreach.domain.FollowUpPolicy;
import com.lumio.outreach.infrastructure.DraftStore;

/**
 * Turns stored drafts into what the candidate sees. A styled email with an address gets the footer Lumio adds below
 * the text when it goes out: who sent it, where the address came from and a link to stop all email sent through
 * Lumio. The footer is built here, not stored, so the candidate can't edit it out and it always has a working link.
 */
@Component
public class DraftViews {

	/** The second follow-up tells the employer it is the last, so there is never a third. */
	private static final int MOST_FOLLOW_UPS = 2;

	private final OptOutService optOut;
	private final int freeRewrites;
	private final FollowUpPolicy followUps;

	public DraftViews(OptOutService optOut, @Value("${lumio.outreach.free-rewrites:3}") int freeRewrites,
			@Value("${lumio.outreach.follow-ups.max:2}") int followUpMax,
			@Value("${lumio.outreach.follow-ups.wait-days:5}") int followUpWaitDays) {
		this.optOut = optOut;
		this.freeRewrites = Math.max(0, freeRewrites);
		this.followUps = new FollowUpPolicy(Math.max(0, Math.min(MOST_FOLLOW_UPS, followUpMax)),
				Duration.ofDays(Math.max(1, followUpWaitDays)));
	}

	public int freeRewrites() {
		return freeRewrites;
	}

	/**
	 * The earliest time the candidate may follow up a sent email, or null when there is nothing to follow up: they said
	 * the employer answered, it bounced, its address was deleted, a follow-up is already open, the application moved on
	 * in the tracker, or none are left.
	 */
	Instant followUpFrom(DraftStore.Row d) {
		if (!d.styled() || d.followUpTo() != null || !DraftStatus.SENT.name().equals(d.status()) || d.recipientEmail() == null
				|| d.bouncedAt() != null || d.repliedAt() != null || d.followUpBlocked()) {
			return null;
		}
		return followUps.nextFrom(d.lastSentAt(), d.followUpsSent()).orElse(null);
	}

	public OutreachResponses.Draft view(DraftStore.Row d) {
		return view(d, d.notice());
	}

	public OutreachResponses.Draft view(DraftStore.Row d, String notice) {
		OutreachResponses.Recipient recipient = d.recipientEmail() == null ? null
				: new OutreachResponses.Recipient(d.recipientEmail(), d.recipientName(), d.recipientRole(), d.recipientSource(),
						d.recipientSourceUrl(), d.recipientConfidence());
		DraftStatus status = DraftStatus.valueOf(d.status());
		String footer = d.styled() && d.recipientEmail() != null ? footer(d.recipientEmail(), d.recipientSource()) : null;
		int rewritesLeft = d.styled() && d.followUpTo() == null ? Math.max(0, freeRewrites - d.rewriteCount()) : 0;
		return new OutreachResponses.Draft(d.id(), d.jobId(), d.jobTitle(), d.company(), d.draftType(), d.style(),
				status.name(), status.group(), d.subject(), d.content(), footer, recipient, d.generator(), d.version(),
				d.createdAt(), d.updatedAt(), d.aiModel(), d.promptVersion(), notice, d.errorCode(), rewritesLeft, d.readyAt(),
				d.sentAt(), d.sentVia(), d.bouncedAt(), d.styled() && d.attachCv(), d.cvFilename(), d.followUpTo(),
				d.followUpNumber(), d.followUpsSent(), followUpFrom(d), d.repliedAt());
	}

	/** The lines below every styled email, in both the plain text and the HTML part of what Gmail sends. */
	public String footer(String email, String source) {
		String where = switch (source == null ? "" : source) {
			case "JOB_POSTING" -> "Lumio found your address in the job listing it was published in.";
			case "COMPANY_SITE" -> "Lumio found your address on your organisation's website.";
			case "OPERATOR" -> "Lumio found your address on a public page its team checked.";
			default -> "The applicant entered your address.";
		};
		return "Sent through Lumio, a job application workspace, at the applicant's request. " + where
				+ " To stop all email sent through Lumio, or to have your address deleted, open " + optOut.link(email);
	}
}
