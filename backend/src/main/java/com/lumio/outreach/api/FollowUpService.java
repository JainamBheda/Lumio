package com.lumio.outreach.api;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.contacts.api.SuppressionService;
import com.lumio.outreach.domain.DraftStatus;
import com.lumio.outreach.domain.DraftText;
import com.lumio.outreach.domain.FollowUpTemplates;
import com.lumio.outreach.infrastructure.DraftStore;

/**
 * Follow-ups to a sent application email. Lumio can't read the candidate's mail, so it never knows whether the employer
 * answered: the candidate asks for each follow-up, can edit it, and sends it with a click like any other email. A reply
 * they mark ends the follow-ups for that email.
 */
@Service
public class FollowUpService {

	static final String PROMPT_VERSION = "follow-up-v1";

	private final DraftStore store;
	private final AccountIdentityService identity;
	private final OutreachFactsReader factsReader;
	private final SuppressionService suppression;
	private final DraftViews views;
	private final DraftPublisher publisher;
	private final TransactionTemplate transactions;
	private final Clock clock;
	private final FollowUpTemplates templates = new FollowUpTemplates();

	public FollowUpService(DraftStore store, AccountIdentityService identity, OutreachFactsReader factsReader,
			SuppressionService suppression, DraftViews views, DraftPublisher publisher,
			PlatformTransactionManager transactionManager, Clock clock) {
		this.store = store;
		this.identity = identity;
		this.factsReader = factsReader;
		this.suppression = suppression;
		this.views = views;
		this.publisher = publisher;
		this.transactions = new TransactionTemplate(transactionManager);
		this.clock = clock;
	}

	/** Writes the next follow-up to a sent email, ready for the candidate to check and send. Free. */
	public OutreachResponses.Draft write(String email, UUID id) {
		UUID owner = identity.requireUserId(email);
		DraftStore.Row first = requireDue(store.findOwned(id, owner).orElseThrow(EmailDraftService::notFound));
		if (suppression.suppressed(first.recipientEmail())) {
			throw conflict("The owner of this address has asked not to get email through Lumio.");
		}
		int number = first.followUpsSent() + 1;
		DraftText text = templates.write(factsReader.read(owner, first.jobId(), first.recipientName()), first.subjectLine(),
				first.content(), first.sentAt(), number);
		return transactions.execute(status -> {
			DraftStore.Row locked = requireDue(store.lockOwned(id, owner).orElseThrow(EmailDraftService::notFound));
			if (locked.followUpsSent() + 1 != number) throw conflict("This email changed meanwhile. Try again.");
			UUID followUp = UUID.randomUUID();
			store.insertFollowUp(followUp, id, number,
					new DraftStore.Written(text.subject(), text.body(), "TEMPLATE", "none", PROMPT_VERSION, null));
			return publisher.publish(followUp);
		});
	}

	/**
	 * The candidate says the employer answered (or takes that back). An answer closes a follow-up that hasn't gone out.
	 * On a follow-up, this is about the email it follows up.
	 */
	public OutreachResponses.Draft replied(String email, UUID id, boolean replied) {
		UUID owner = identity.requireUserId(email);
		DraftStore.Row chosen = store.findOwned(id, owner).orElseThrow(EmailDraftService::notFound);
		UUID first = chosen.followUpTo() == null ? id : chosen.followUpTo();
		return transactions.execute(status -> {
			DraftStore.Row row = store.lockOwned(first, owner).orElseThrow(EmailDraftService::notFound);
			if (!row.styled() || !DraftStatus.SENT.name().equals(row.status())) {
				throw conflict("Only a sent email can be marked as answered.");
			}
			if (replied) {
				for (DraftStore.Row followUp : store.lockOpenFollowUps(first)) {
					if (DraftStatus.SENDING.name().equals(followUp.status())) {
						throw conflict("A follow-up is waiting to be sent. Cancel sending it first.");
					}
					store.moveTo(followUp.id(), DraftStatus.CLOSED.name());
					publisher.publish(followUp.id());
				}
			}
			store.replied(first, replied);
			return publisher.publish(first);
		});
	}

	private DraftStore.Row requireDue(DraftStore.Row row) {
		Instant from = views.followUpFrom(row);
		if (from == null) throw conflict("There's no follow-up to write for this email.");
		if (from.isAfter(clock.instant())) throw conflict("It's too soon to follow up. Give them a few days to answer.");
		return row;
	}

	private static ApiException conflict(String detail) {
		return new ApiException(409, ErrorCodes.CONFLICT, "Not possible now", detail);
	}
}
