package com.lumio.outreach.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.contacts.api.OptOutService;
import com.lumio.outreach.domain.DraftStatus;
import com.lumio.outreach.infrastructure.DraftStore;

/**
 * Turns stored drafts into what the candidate sees. A styled email with an address gets the footer Lumio adds below
 * the text when it goes out: who sent it, where the address came from and a link to stop all email sent through
 * Lumio. The footer is built here, not stored, so the candidate can't edit it out and it always has a working link.
 */
@Component
public class DraftViews {

	private final OptOutService optOut;
	private final int freeRewrites;

	public DraftViews(OptOutService optOut, @Value("${lumio.outreach.free-rewrites:3}") int freeRewrites) {
		this.optOut = optOut;
		this.freeRewrites = Math.max(0, freeRewrites);
	}

	public int freeRewrites() {
		return freeRewrites;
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
		int rewritesLeft = d.styled() ? Math.max(0, freeRewrites - d.rewriteCount()) : 0;
		return new OutreachResponses.Draft(d.id(), d.jobId(), d.jobTitle(), d.company(), d.draftType(), d.style(),
				status.name(), status.group(), d.subject(), d.content(), footer, recipient, d.generator(), d.version(),
				d.createdAt(), d.updatedAt(), d.aiModel(), d.promptVersion(), notice, d.errorCode(), rewritesLeft, d.readyAt(),
				d.sentAt(), d.sentVia(), d.bouncedAt());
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
