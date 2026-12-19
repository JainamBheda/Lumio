package com.lumio.outreach.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.events.AddressSuppressed;
import com.lumio.contacts.api.AddressCheckService;
import com.lumio.credits.api.CreditService;
import com.lumio.outreach.domain.DraftStatus;
import com.lumio.outreach.domain.EmailStyle;
import com.lumio.outreach.domain.StyledTemplates;
import com.lumio.outreach.infrastructure.DraftStore;
import com.lumio.profile.api.MatchProfileService;

/**
 * What the candidate does with a styled email: add an address, rewrite it, retry a failed one, mark it sent (from
 * their own mail app), leave their CV off it or set it aside. Sending through Gmail is {@link EmailSendService}.
 */
@Service
public class EmailDraftService {

	static final String OPTED_OUT_NOTICE = "Lumio can't send to the address this was going to: its owner asked not to "
			+ "get email through Lumio, or email to it bounced. Add a different address, or close this draft.";
	static final String FOLLOW_UP_OPTED_OUT_NOTICE = "Lumio closed this follow-up: the owner of the address asked not to "
			+ "get email through Lumio, or email to it bounced.";

	private final DraftStore store;
	private final AccountIdentityService identity;
	private final AddressCheckService addresses;
	private final CreditService credits;
	private final OutreachFactsReader factsReader;
	private final StyledDraftWriter writer;
	private final MatchProfileService profiles;
	private final DraftBatchService batches;
	private final DraftViews views;
	private final DraftPublisher publisher;
	private final ApplicationTracking tracking;
	private final OutreachStream stream;
	private final TransactionTemplate transactions;
	private final Clock clock;
	private final Duration hold;

	public EmailDraftService(DraftStore store, AccountIdentityService identity, AddressCheckService addresses,
			CreditService credits, OutreachFactsReader factsReader, StyledDraftWriter writer, MatchProfileService profiles,
			DraftBatchService batches, DraftViews views, DraftPublisher publisher, ApplicationTracking tracking,
			OutreachStream stream, PlatformTransactionManager transactionManager, Clock clock,
			@Value("${lumio.outreach.hold-minutes:120}") int holdMinutes) {
		this.store = store;
		this.identity = identity;
		this.addresses = addresses;
		this.credits = credits;
		this.factsReader = factsReader;
		this.writer = writer;
		this.profiles = profiles;
		this.batches = batches;
		this.views = views;
		this.publisher = publisher;
		this.tracking = tracking;
		this.stream = stream;
		this.transactions = new TransactionTemplate(transactionManager);
		this.clock = clock;
		this.hold = Duration.ofMinutes(Math.max(5, holdMinutes));
	}

	public SseEmitter stream(String email) {
		return stream.open(identity.requireUserId(email));
	}

	@Transactional(readOnly = true)
	public OutreachResponses.Styles styles(String email) {
		String chosen = profiles.outreachStyle(identity.requireUserId(email));
		return new OutreachResponses.Styles(EmailStyle.parse(chosen).map(Enum::name).orElse(null), Arrays.stream(EmailStyle.values())
				.map(s -> new OutreachResponses.Style(s.name(), s.label(), s.minWords(), s.maxWords())).toList());
	}

	/** The listings that already have a styled email, so Apply Jobs opens that email instead of drafting another. */
	@Transactional(readOnly = true)
	public List<OutreachResponses.DraftedJob> draftedJobs(String email) {
		return store.styledJobs(identity.requireUserId(email)).stream()
				.map(row -> new OutreachResponses.DraftedJob(row.jobId(), row.draftId(), row.status())).toList();
	}

	public OutreachResponses.Styles saveStyle(String email, OutreachRequests.StyleRequest request) {
		EmailStyle style = DraftBatchService.style(request.style());
		profiles.saveOutreachStyle(identity.requireUserId(email), style.name());
		return styles(email);
	}

	/**
	 * Sets the address an email goes to, typed by the candidate. A draft that was waiting for one becomes ready, and its
	 * credit is spent then (unless it was spent before, for a draft whose earlier address opted out).
	 */
	public OutreachResponses.Draft recipient(String email, UUID id, OutreachRequests.RecipientRequest request) {
		UUID owner = identity.requireUserId(email);
		AddressCheckService.Checked checked = addresses.check(request.email());
		if (!checked.usable()) throw unusable(checked.problem());
		String name = request.name() == null || request.name().isBlank() ? null : clip(request.name().strip(), 160);
		return transactions.execute(status -> {
			DraftStore.Row row = editable(store.lockOwned(id, owner).orElseThrow(EmailDraftService::notFound));
			if (row.followUpTo() != null) throw conflict("A follow-up goes to the address your first email went to.");
			store.recipient(id, new DraftStore.Recipient(null, checked.email(), checked.hash(), name, null, "CANDIDATE", null,
					null));
			String greeted = StyledTemplates.regreet(row.content(), row.company(), name);
			if (!greeted.equals(row.content())) store.edit(id, row.subject(), greeted);
			if (DraftStatus.NEEDS_USER.name().equals(row.status())) {
				if (row.readyAt() == null) {
					var reservation = credits.reserve(owner, id, "Outreach draft", "draft:" + id + ":address", hold);
					credits.commit(reservation.id());
				}
				store.ready(id);
			}
			return publish(id, null);
		});
	}

	/**
	 * Writes the email again, in the same style or another. The first few rewrites of each draft are free; after that
	 * each costs a credit. The candidate's own edits are replaced.
	 */
	public OutreachResponses.Draft rewrite(String email, UUID id, OutreachRequests.RewriteRequest request) {
		UUID owner = identity.requireUserId(email);
		if (request.useAi() && !request.consent()) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Consent required",
					"Confirm what may be shared before using AI.");
		}
		DraftStore.Row row = editable(store.findOwned(id, owner).orElseThrow(EmailDraftService::notFound));
		if (row.followUpTo() != null) throw conflict("A follow-up has no styles. Edit the text instead.");
		EmailStyle style = request.style() == null || request.style().isBlank() ? EmailStyle.valueOf(row.style())
				: DraftBatchService.style(request.style());
		if (row.rewriteCount() >= views.freeRewrites() && credits.balance(owner).available() < 1) {
			throw new ApiException(402, ErrorCodes.INSUFFICIENT_CREDITS, "No credits left",
					"You've used the free rewrites for this draft and have no credits left.");
		}
		var facts = factsReader.read(owner, row.jobId(), row.recipientName());
		var written = writer.write(owner, style, facts, request.useAi(), new StyledDraftWriter.Progress() {
			@Override
			public void text(String chunk) {
				stream.delta(owner, id, chunk);
			}

			@Override
			public void restart() {
				stream.reset(owner, id);
			}
		});
		Instant consentAt = request.useAi() ? clock.instant() : null;
		return transactions.execute(status -> {
			DraftStore.Row locked = editable(store.lockOwned(id, owner).orElseThrow(EmailDraftService::notFound));
			if (locked.rewriteCount() >= views.freeRewrites()) {
				var reservation = credits.reserve(owner, id, "Outreach rewrite",
						"rewrite:" + id + ":" + (locked.rewriteCount() + 1), hold);
				credits.commit(reservation.id());
			}
			store.rewritten(id, style.name(), written, true, consentAt);
			return publish(id, written.notice());
		});
	}

	/** Whether the candidate's CV goes with an email that hasn't been sent. */
	public OutreachResponses.Draft attachCv(String email, UUID id, boolean attach) {
		UUID owner = identity.requireUserId(email);
		return transactions.execute(status -> {
			editable(store.lockOwned(id, owner).orElseThrow(EmailDraftService::notFound));
			store.attachCv(id, attach);
			return publish(id, null);
		});
	}

	/** Queues a failed draft again, holding a new credit. */
	public OutreachResponses.Draft retry(String email, UUID id) {
		UUID owner = identity.requireUserId(email);
		return transactions.execute(status -> {
			DraftStore.Row row = store.lockOwned(id, owner).orElseThrow(EmailDraftService::notFound);
			if (!row.styled() || !DraftStatus.FAILED.name().equals(row.status())) throw conflict("Only a failed draft can be retried.");
			var reservation = credits.reserve(owner, id, "Outreach draft", "draft:" + id + ":" + UUID.randomUUID(), hold);
			store.requeue(id, row.style(), row.batchId(), reservation.id(), row.aiConsentAt());
			batches.enqueue(id);
			return publish(id, null);
		});
	}

	/** The candidate sent it themselves (from their mail app). */
	public OutreachResponses.Draft markSent(String email, UUID id) {
		OutreachResponses.Draft sent = move(email, id, DraftStatus.SENT,
				"Only a ready draft with an address can be marked as sent.");
		if (sent.followUpTo() == null) tracking.emailSent(identity.requireUserId(email), sent.jobId());
		return sent;
	}

	/** Set aside; kept for the record until deleted. */
	public OutreachResponses.Draft close(String email, UUID id) {
		return move(email, id, DraftStatus.CLOSED, "This draft can't be closed now.");
	}

	private OutreachResponses.Draft move(String email, UUID id, DraftStatus to, String refusal) {
		UUID owner = identity.requireUserId(email);
		return transactions.execute(status -> {
			DraftStore.Row row = store.lockOwned(id, owner).orElseThrow(EmailDraftService::notFound);
			if (!row.styled() || !DraftStatus.valueOf(row.status()).canMoveTo(to)) throw conflict(refusal);
			if (to == DraftStatus.SENT) {
				// A draft in the send queue is Gmail's to send; cancel it first to send it another way.
				if (row.recipientEmail() == null || !DraftStatus.READY.name().equals(row.status())) throw conflict(refusal);
				store.sent(id, "MANUAL", null);
			}
			else {
				store.moveTo(id, to.name());
			}
			return publish(id, null);
		});
	}

	/**
	 * An address was opted out or removed: unsent drafts stop using it and wait for another address; when the person
	 * asked for their data to be deleted, sent and closed drafts lose it too. Runs in the suppressing transaction.
	 */
	@EventListener
	public void on(AddressSuppressed event) {
		for (DraftStore.Row row : store.dropRecipient(event.emailHash(), event.erase(), OPTED_OUT_NOTICE,
				FOLLOW_UP_OPTED_OUT_NOTICE)) {
			publish(row.id(), null);
		}
	}

	private OutreachResponses.Draft publish(UUID id, String notice) {
		return publisher.publish(id, notice);
	}

	private static DraftStore.Row editable(DraftStore.Row row) {
		if (!row.styled() || !DraftStatus.valueOf(row.status()).editable()) {
			throw conflict("This draft can't be changed now.");
		}
		return row;
	}

	private static ApiException unusable(AddressCheckService.Problem problem) {
		return switch (problem) {
			case INVALID -> new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid address", "Enter a valid email address.");
			case NOT_FOR_HIRING -> new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Not a hiring address",
					"This looks like a no-reply or non-hiring mailbox. Use an address the employer gives for applications.");
			case DISPOSABLE -> new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Throwaway address",
					"Addresses on throwaway email services can't be used.");
			case NO_MAIL -> new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Domain takes no email",
					"That domain doesn't accept email. Check the address.");
			case SUPPRESSED -> new ApiException(409, ErrorCodes.CONFLICT, "Address opted out",
					"The owner of this address has asked not to get email through Lumio.");
		};
	}

	private static ApiException conflict(String detail) {
		return new ApiException(409, ErrorCodes.CONFLICT, "Not possible now", detail);
	}

	static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND.value(), ErrorCodes.NOT_FOUND, "Draft not found",
				"The requested draft is unavailable.");
	}

	private static String clip(String value, int max) {
		return value.length() <= max ? value : value.substring(0, max);
	}
}
