package com.lumio.outreach.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.events.AddressSuppressed;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.contacts.api.OptOutService;
import com.lumio.contacts.api.SuppressionService;
import com.lumio.gmail.api.GmailConnections;
import com.lumio.gmail.api.GmailSendException;
import com.lumio.outreach.domain.DraftStatus;
import com.lumio.outreach.domain.OutgoingEmail;
import com.lumio.outreach.domain.SendPolicy;
import com.lumio.outreach.infrastructure.DraftStore;
import com.lumio.outreach.infrastructure.SendStore;
import com.lumio.profile.api.MatchProfileService;

/**
 * Sends ready emails from the candidate's Gmail, only the ones they clicked Send for. Each candidate has one queue,
 * worked by a {@code GMAIL_SEND} task: one email per run, a random gap after each, a daily limit, and a limit per
 * recipient across all candidates. A send is claimed before Gmail is called; any problem pauses the queue until the
 * candidate resumes it, and an email whose outcome is unknown goes back to the candidate instead of being sent again.
 */
@Service
public class EmailSendService {

	public static final String TASK = "GMAIL_SEND";
	public static final int MAX_PER_REQUEST = 100;
	private static final Logger log = LoggerFactory.getLogger(EmailSendService.class);

	static final String UNCONFIRMED_NOTICE = "Lumio couldn't confirm whether this email went out. Check the Sent folder "
			+ "in Gmail: if it's there, mark it as sent; if not, send it again.";
	static final String REFUSED_NOTICE = "Gmail refused this email. Check the address and the text, then send it again.";
	static final String BOUNCED_NOTICE = "You marked this email as bounced. Lumio won't send to this address for you again.";
	static final String SUPPRESSED_NOTICE = EmailDraftService.OPTED_OUT_NOTICE;

	private static final Map<String, String> PAUSES = Map.of(
			"GMAIL_NOT_CONNECTED", "Gmail isn't connected. Connect it in Settings, then resume sending.",
			"GMAIL_RECONNECT", "Google asked Lumio to connect to your Gmail again. Reconnect in Settings, then resume sending.",
			"GMAIL_RATE_LIMITED", "Gmail asked Lumio to slow down. Wait a while, then resume sending.",
			"GMAIL_UNREACHABLE", "Lumio couldn't reach Gmail. Resume sending to try again.",
			"GMAIL_REFUSED", "Gmail refused the last email, so it's back with your drafts. Check it, then resume sending.",
			"SEND_UNCONFIRMED", "Lumio couldn't confirm whether the last email went out, so it's back with your drafts. "
					+ "Check your Gmail Sent folder, then resume sending.");

	private final DraftStore drafts;
	private final SendStore sends;
	private final GmailConnections gmail;
	private final SuppressionService suppression;
	private final OptOutService optOut;
	private final MatchProfileService profiles;
	private final AccountIdentityService identity;
	private final DraftViews views;
	private final OutreachStream stream;
	private final TaskQueue tasks;
	private final TransactionTemplate transactions;
	private final Clock clock;
	private final SendPolicy policy;
	private final int bounceReportsToSuppress;

	public EmailSendService(DraftStore drafts, SendStore sends, GmailConnections gmail, SuppressionService suppression,
			OptOutService optOut, MatchProfileService profiles, AccountIdentityService identity, DraftViews views,
			OutreachStream stream, TaskQueue tasks, PlatformTransactionManager transactionManager, Clock clock,
			@Value("${lumio.outreach.sending.daily-limit:20}") int dailyLimit,
			@Value("${lumio.outreach.sending.min-spacing-seconds:45}") int minSpacing,
			@Value("${lumio.outreach.sending.max-spacing-seconds:150}") int maxSpacing,
			@Value("${lumio.outreach.sending.recipient-limit:3}") int recipientLimit,
			@Value("${lumio.outreach.sending.recipient-window-days:7}") int recipientWindowDays,
			@Value("${lumio.outreach.sending.bounce-reports-to-suppress:2}") int bounceReportsToSuppress) {
		this.drafts = drafts;
		this.sends = sends;
		this.gmail = gmail;
		this.suppression = suppression;
		this.optOut = optOut;
		this.profiles = profiles;
		this.identity = identity;
		this.views = views;
		this.stream = stream;
		this.tasks = tasks;
		this.transactions = new TransactionTemplate(transactionManager);
		this.clock = clock;
		this.policy = new SendPolicy(Math.max(1, dailyLimit), Duration.ofSeconds(Math.max(0, minSpacing)),
				Duration.ofSeconds(Math.max(Math.max(0, minSpacing), maxSpacing)), Math.max(1, recipientLimit),
				Duration.ofDays(Math.max(1, recipientWindowDays)));
		this.bounceReportsToSuppress = Math.max(1, bounceReportsToSuppress);
	}

	public OutreachResponses.SendQueue state(String email) {
		return state(identity.requireUserId(email));
	}

	/**
	 * Puts ready emails in the candidate's send queue, in the order given. Emails that can't go are reported, not
	 * refused as a whole. Clicking Send also restarts a paused queue: the click is the candidate's decision.
	 */
	public OutreachResponses.Sends send(String email, OutreachRequests.SendRequest request) {
		UUID owner = identity.requireUserId(email);
		List<UUID> ids = new ArrayList<>(new LinkedHashSet<>(request.draftIds()));
		if (ids.isEmpty() || ids.size() > MAX_PER_REQUEST) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Too many emails",
					"Choose between 1 and " + MAX_PER_REQUEST + " emails to send.");
		}
		requireConnected(owner);
		return transactions.execute(status -> {
			SendStore.Queue queue = sends.lockQueue(owner);
			Instant now = clock.instant();
			List<UUID> queued = new ArrayList<>();
			List<OutreachResponses.SendSkipped> skipped = new ArrayList<>();
			for (UUID id : ids) {
				String reason = enqueue(owner, id, now);
				if (reason == null) queued.add(id);
				else skipped.add(new OutreachResponses.SendSkipped(id, reason));
			}
			if (!queued.isEmpty()) {
				if (queue.paused()) sends.resume(owner);
				schedule(owner, queue.nextAt(), now);
			}
			OutreachResponses.SendQueue state = state(owner);
			stream.queue(owner, state);
			return new OutreachResponses.Sends(queued, skipped, state);
		});
	}

	/** Takes a waiting email out of the queue; it is ready again. One already going out can't be stopped. */
	public OutreachResponses.Draft cancel(String email, UUID draftId) {
		UUID owner = identity.requireUserId(email);
		return transactions.execute(status -> {
			DraftStore.Row row = drafts.lockOwned(draftId, owner).orElseThrow(EmailDraftService::notFound);
			if (!DraftStatus.SENDING.name().equals(row.status())) throw conflict("This email isn't waiting to be sent.");
			Optional<SendStore.Send> send = sends.lockOpenFor(draftId);
			if (send.isPresent() && "SENDING".equals(send.get().status())) {
				throw conflict("This email is going out now and can't be stopped.");
			}
			send.ifPresent(s -> sends.cancel(s.id(), "CANCELLED"));
			drafts.unsent(draftId, null, null);
			stream.queue(owner, state(owner));
			return publish(draftId);
		});
	}

	/** Restarts a paused queue. */
	public OutreachResponses.SendQueue resume(String email) {
		UUID owner = identity.requireUserId(email);
		requireConnected(owner);
		return transactions.execute(status -> {
			SendStore.Queue queue = sends.lockQueue(owner);
			sends.resume(owner);
			if (sends.queuedCount(owner) > 0) schedule(owner, queue.nextAt(), clock.instant());
			OutreachResponses.SendQueue state = state(owner);
			stream.queue(owner, state);
			return state;
		});
	}

	/**
	 * The candidate saw a bounce for a sent email (Lumio can't read their inbox). Lumio stops sending to the address
	 * for them; once enough candidates report the same address, it is suppressed for everyone.
	 */
	public OutreachResponses.Draft bounced(String email, UUID draftId) {
		UUID owner = identity.requireUserId(email);
		return transactions.execute(status -> {
			DraftStore.Row row = drafts.lockOwned(draftId, owner).orElseThrow(EmailDraftService::notFound);
			if (!DraftStatus.SENT.name().equals(row.status()) || row.recipientEmail() == null) {
				throw conflict("Only a sent email can be marked as bounced.");
			}
			if (row.bouncedAt() == null) {
				drafts.bounced(draftId, BOUNCED_NOTICE);
				Instant since = clock.instant().minus(Duration.ofDays(90));
				if (drafts.bounceReporters(row.recipientHash(), since) >= bounceReportsToSuppress) {
					suppression.suppress(row.recipientEmail(), SuppressionService.Reason.BOUNCED);
				}
			}
			return publish(draftId);
		});
	}

	/** One run of a candidate's queue: settle what a stopped run left behind, then send at most one email. */
	public void run(UUID owner) {
		Boolean open = transactions.execute(status -> settleClaims(owner));
		if (!Boolean.TRUE.equals(open)) return;
		Claimed claimed = transactions.execute(status -> claimNext(owner));
		if (claimed == null) return;
		try {
			GmailConnections.Sent sent = gmail.send(owner, claimed.message());
			transactions.executeWithoutResult(status -> delivered(owner, claimed, sent));
		}
		catch (GmailSendException failure) {
			log.warn("Gmail send failed ({})", failure.kind());
			transactions.executeWithoutResult(status -> failed(owner, claimed, failure.kind()));
		}
		catch (RuntimeException unexpected) {
			// Lumio can't tell how far it got, so it treats the email as possibly sent.
			log.error("Gmail send failed unexpectedly ({})", unexpected.getClass().getName());
			transactions.executeWithoutResult(status -> failed(owner, claimed, GmailSendException.Kind.UNKNOWN));
		}
	}

	/** Starts queues whose next send is due: after the daily limit lifts, or a task that was lost. */
	@Scheduled(fixedDelayString = "${lumio.outreach.sending.sweep-delay-ms:60000}",
			initialDelayString = "${lumio.outreach.sending.sweep-delay-ms:60000}")
	public void sweep() {
		try {
			for (UUID owner : sends.due(clock.instant(), 200)) {
				if (!tasks.outstanding(TASK, owner.toString())) schedule(owner, null, clock.instant());
			}
		}
		catch (RuntimeException exception) {
			log.error("Send queue sweep failed ({})", exception.getClass().getName());
		}
	}

	/** A suppressed address leaves every queue (the drafts themselves are handled by {@link EmailDraftService}). */
	@EventListener
	public void on(AddressSuppressed event) {
		for (UUID owner : sends.cancelQueuedTo(event.emailHash(), "OPTED_OUT")) stream.queue(owner, state(owner));
	}

	OutreachResponses.SendQueue state(UUID owner) {
		GmailConnections.Status connection = gmail.status(owner);
		String gmailState = !connection.available() ? "OFF" : connection.connected() ? "CONNECTED"
				: connection.reconnect() ? "RECONNECT" : "NOT_CONNECTED";
		Optional<SendStore.Queue> queue = sends.queue(owner);
		Instant now = clock.instant();
		List<Instant> attempts = sends.attemptsSince(owner, now.minus(SendPolicy.DAY));
		int queued = sends.queuedCount(owner);
		Instant nextAt = null;
		if (queued > 0) {
			Instant spaced = queue.map(SendStore.Queue::nextAt).filter(at -> at.isAfter(now)).orElse(now);
			Instant limit = policy.dailyLimitUntil(attempts, now).orElse(now);
			nextAt = spaced.isAfter(limit) ? spaced : limit;
		}
		String code = queue.filter(SendStore.Queue::paused).map(SendStore.Queue::pauseCode).orElse(null);
		return new OutreachResponses.SendQueue(gmailState, connection.connected() ? connection.address() : null, queued,
				policy.sentInLastDay(attempts, now), policy.dailyLimit(), code != null, code,
				code == null ? null : PAUSES.getOrDefault(code, "Sending is paused. Resume when you're ready."), nextAt);
	}

	/** Null when the draft went in the queue, otherwise why not. Runs in the caller's transaction. */
	private String enqueue(UUID owner, UUID id, Instant now) {
		DraftStore.Row row = drafts.lockOwned(id, owner).orElse(null);
		if (row == null || !row.styled() || !DraftStatus.READY.name().equals(row.status()) || row.recipientEmail() == null) {
			return "NOT_READY";
		}
		if (suppression.suppressed(row.recipientEmail())) return "OPTED_OUT";
		if (drafts.bouncedFor(owner, row.recipientHash())) return "BOUNCED";
		if (!policy.recipientAllowed(sends.toRecipientSince(row.recipientHash(), now.minus(policy.recipientWindow()), null))) {
			return "RECIPIENT_LIMIT";
		}
		sends.queue(UUID.randomUUID(), owner, id, row.recipientHash());
		drafts.sending(id);
		publish(id);
		return null;
	}

	/** Claims a stopped run left behind may have gone out: never sent again, handed back to the candidate. */
	private boolean settleClaims(UUID owner) {
		SendStore.Queue queue = sends.lockQueue(owner);
		List<SendStore.Send> stale = sends.claimed(owner);
		if (stale.isEmpty()) return !queue.paused();
		for (SendStore.Send send : stale) {
			sends.unknown(send.id(), "SEND_UNCONFIRMED");
			if (send.draftId() != null) handBack(send.draftId(), "SEND_UNCONFIRMED", UNCONFIRMED_NOTICE);
		}
		pause(owner, "SEND_UNCONFIRMED");
		return false;
	}

	private record Claimed(UUID sendId, UUID draftId, byte[] message) { }

	private Claimed claimNext(UUID owner) {
		SendStore.Queue queue = sends.lockQueue(owner);
		if (queue.paused()) return null;
		Instant now = clock.instant();
		Optional<Instant> wait = policy.dailyLimitUntil(sends.attemptsSince(owner, now.minus(SendPolicy.DAY)), now);
		if (wait.isPresent()) {
			// The sweep starts the queue again when the oldest send leaves the 24-hour window.
			sends.nextAt(owner, wait.get());
			stream.queue(owner, state(owner));
			return null;
		}
		for (SendStore.Send waiting : sends.queued(owner)) {
			if (waiting.draftId() == null) {
				sends.cancel(waiting.id(), "DRAFT_REMOVED");
				continue;
			}
			// Draft first, then the send: the same order as cancelling, so the two never deadlock.
			DraftStore.Row draft = drafts.lock(waiting.draftId()).orElse(null);
			SendStore.Send send = sends.lock(waiting.id()).orElse(null);
			if (send == null || !"QUEUED".equals(send.status())) continue;
			if (draft == null || !DraftStatus.SENDING.name().equals(draft.status()) || draft.recipientEmail() == null
					|| !send.recipientHash().equals(draft.recipientHash())) {
				sends.cancel(send.id(), "DRAFT_CHANGED");
				continue;
			}
			if (suppression.suppressed(draft.recipientEmail())) {
				sends.cancel(send.id(), "OPTED_OUT");
				handBack(draft.id(), "RECIPIENT_OPTED_OUT", SUPPRESSED_NOTICE);
				continue;
			}
			int recent = sends.toRecipientSince(send.recipientHash(), now.minus(policy.recipientWindow()), send.id());
			if (!policy.recipientAllowed(recent)) {
				sends.cancel(send.id(), "RECIPIENT_LIMIT");
				handBack(draft.id(), "RECIPIENT_LIMIT", "This address has had " + policy.recipientLimit()
						+ " emails through Lumio in the last " + policy.recipientWindow().toDays()
						+ " days, so Lumio held this one back. Try again in a few days.");
				continue;
			}
			Optional<String> from = gmail.address(owner);
			if (from.isEmpty()) {
				pause(owner, gmail.status(owner).reconnect() ? "GMAIL_RECONNECT" : "GMAIL_NOT_CONNECTED");
				return null;
			}
			byte[] message;
			try {
				message = message(owner, draft, from.get(), now);
			}
			catch (IllegalArgumentException unusable) {
				sends.cancel(send.id(), "GMAIL_REFUSED");
				handBack(draft.id(), "GMAIL_REFUSED", REFUSED_NOTICE);
				continue;
			}
			sends.claim(send.id());
			return new Claimed(send.id(), draft.id(), message);
		}
		stream.queue(owner, state(owner));
		return null;
	}

	private void delivered(UUID owner, Claimed claimed, GmailConnections.Sent sent) {
		sends.lockQueue(owner);
		sends.sent(claimed.sendId(), sent.messageId(), sent.threadId());
		drafts.lock(claimed.draftId()).ifPresent(draft -> {
			// It went out even if its address was opted out while it was being sent, or if a run that took over too
			// early already handed it back as unconfirmed.
			boolean handedBack = DraftStatus.READY.name().equals(draft.status()) && "SEND_UNCONFIRMED".equals(draft.errorCode());
			if (handedBack || DraftStatus.SENDING.name().equals(draft.status())
					|| DraftStatus.NEEDS_USER.name().equals(draft.status())) {
				drafts.sent(draft.id(), "GMAIL");
				publish(draft.id());
			}
		});
		Duration gap = policy.spacing(ThreadLocalRandom.current());
		sends.nextAt(owner, clock.instant().plus(gap));
		if (sends.queuedCount(owner) > 0) tasks.enqueue(TASK, owner.toString(), Map.of("user", owner.toString()), gap, 3);
		stream.queue(owner, state(owner));
	}

	private void failed(UUID owner, Claimed claimed, GmailSendException.Kind kind) {
		sends.lockQueue(owner);
		switch (kind) {
			case NOT_CONNECTED -> notSent(owner, claimed, "GMAIL_NOT_CONNECTED");
			case RECONNECT -> notSent(owner, claimed, "GMAIL_RECONNECT");
			case RATE_LIMITED -> notSent(owner, claimed, "GMAIL_RATE_LIMITED");
			case UNREACHABLE -> notSent(owner, claimed, "GMAIL_UNREACHABLE");
			case REFUSED -> {
				sends.cancel(claimed.sendId(), "GMAIL_REFUSED");
				handBack(claimed.draftId(), "GMAIL_REFUSED", REFUSED_NOTICE);
				pause(owner, "GMAIL_REFUSED");
			}
			case UNKNOWN -> {
				sends.unknown(claimed.sendId(), "SEND_UNCONFIRMED");
				handBack(claimed.draftId(), "SEND_UNCONFIRMED", UNCONFIRMED_NOTICE);
				pause(owner, "SEND_UNCONFIRMED");
			}
		}
	}

	/** Gmail certainly didn't send it: it waits in the queue, which pauses until the candidate resumes it. */
	private void notSent(UUID owner, Claimed claimed, String code) {
		sends.unclaim(claimed.sendId(), code);
		pause(owner, code);
	}

	private void pause(UUID owner, String code) {
		sends.pause(owner, code);
		stream.queue(owner, state(owner));
	}

	/** Out of the queue and back with the candidate's ready drafts, with an explanation. */
	private void handBack(UUID draftId, String code, String notice) {
		drafts.lock(draftId).ifPresent(draft -> {
			if (DraftStatus.SENDING.name().equals(draft.status()) && draft.recipientEmail() != null) {
				drafts.unsent(draftId, code, notice);
				publish(draftId);
			}
		});
	}

	private byte[] message(UUID owner, DraftStore.Row draft, String from, Instant now) {
		String name = profiles.outreachProfile(owner).fullName();
		String subject = draft.subject() == null || draft.subject().isBlank()
				? "Application: " + draft.jobTitle() : draft.subject();
		return new OutgoingEmail(from, name, draft.recipientEmail(), draft.recipientName(), subject, draft.content(),
				views.footer(draft.recipientEmail(), draft.recipientSource()), optOut.oneClickLink(draft.recipientEmail()))
				.toMime(now);
	}

	private void schedule(UUID owner, Instant nextAt, Instant now) {
		Duration delay = nextAt != null && nextAt.isAfter(now) ? Duration.between(now, nextAt) : Duration.ZERO;
		tasks.enqueue(TASK, owner.toString(), Map.of("user", owner.toString()), delay, 3);
	}

	private void requireConnected(UUID owner) {
		GmailConnections.Status connection = gmail.status(owner);
		if (!connection.available()) {
			throw new ApiException(409, ErrorCodes.GMAIL_UNAVAILABLE, "Gmail sending is off",
					"Sending from Gmail isn't switched on yet. Copy the email or open it in your mail app.");
		}
		if (!connection.connected()) {
			throw new ApiException(409, ErrorCodes.GMAIL_NOT_CONNECTED, "Gmail not connected",
					connection.reconnect() ? "Reconnect Gmail in Settings to send from your inbox."
							: "Connect Gmail in Settings to send from your inbox.");
		}
	}

	private OutreachResponses.Draft publish(UUID id) {
		DraftStore.Row row = drafts.find(id).orElseThrow(EmailDraftService::notFound);
		OutreachResponses.Draft view = views.view(row);
		stream.draft(row.userId(), view);
		return view;
	}

	private static ApiException conflict(String detail) {
		return new ApiException(409, ErrorCodes.CONFLICT, "Not possible now", detail);
	}
}
