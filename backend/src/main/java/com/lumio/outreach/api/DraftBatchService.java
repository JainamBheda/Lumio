package com.lumio.outreach.api;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.analytics.ProductEvents;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.privacy.EmailHash;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.contacts.api.AddressCheckService;
import com.lumio.contacts.api.ContactDiscoveryService;
import com.lumio.contacts.api.ContactPrefetchService;
import com.lumio.credits.api.CreditService;
import com.lumio.jobs.api.JobCatalogService;
import com.lumio.outreach.domain.DraftStatus;
import com.lumio.outreach.domain.EmailStyle;
import com.lumio.outreach.domain.StyledTemplates;
import com.lumio.outreach.infrastructure.DraftStore;
import com.lumio.profile.api.MatchProfileService;

/**
 * Styled application emails for many listings at once. Queuing holds one credit per draft; a background task finds a
 * published address, writes the email and spends the credit once it is ready. The credit is handed back if the work
 * fails, stalls, finds no address (the candidate adds one later and pays then) or the draft is removed first.
 */
@Service
public class DraftBatchService {

	public static final String TASK = "OUTREACH_DRAFT";
	static final String NO_CONTACT_NOTICE = "No published hiring address was found for this listing. Add one you "
			+ "found yourself to finish this draft; the credit is used then.";
	private static final Logger log = LoggerFactory.getLogger(DraftBatchService.class);

	private final DraftStore store;
	private final AccountIdentityService identity;
	private final JobCatalogService jobs;
	private final CreditService credits;
	private final TaskQueue tasks;
	private final ContactDiscoveryService discovery;
	private final ContactPrefetchService prefetch;
	private final AddressCheckService addresses;
	private final OutreachFactsReader factsReader;
	private final StyledDraftWriter writer;
	private final MatchProfileService profiles;
	private final DraftViews views;
	private final OutreachStream stream;
	private final ProductEvents events;
	private final TransactionTemplate transactions;
	private final Clock clock;
	private final int batchMax;
	private final Duration hold;
	private final Duration stuck;

	public DraftBatchService(DraftStore store, AccountIdentityService identity, JobCatalogService jobs, CreditService credits,
			TaskQueue tasks, ContactDiscoveryService discovery, ContactPrefetchService prefetch, AddressCheckService addresses,
			OutreachFactsReader factsReader, StyledDraftWriter writer, MatchProfileService profiles, DraftViews views, OutreachStream stream,
			ProductEvents events, PlatformTransactionManager transactionManager, Clock clock,
			@Value("${lumio.outreach.batch-max:20}") int batchMax,
			@Value("${lumio.outreach.hold-minutes:120}") int holdMinutes,
			@Value("${lumio.outreach.stuck-minutes:15}") int stuckMinutes) {
		this.store = store;
		this.identity = identity;
		this.jobs = jobs;
		this.credits = credits;
		this.tasks = tasks;
		this.discovery = discovery;
		this.prefetch = prefetch;
		this.addresses = addresses;
		this.factsReader = factsReader;
		this.writer = writer;
		this.profiles = profiles;
		this.views = views;
		this.stream = stream;
		this.events = events;
		this.transactions = new TransactionTemplate(transactionManager);
		this.clock = clock;
		this.batchMax = Math.max(1, Math.min(50, batchMax));
		this.hold = Duration.ofMinutes(Math.max(5, holdMinutes));
		this.stuck = Duration.ofMinutes(Math.max(1, stuckMinutes));
	}

	/**
	 * Queues one styled email per listing, each in its own transaction, until credits run out. Listings already drafted
	 * (in any style) or not visible to the candidate are skipped and reported. Remembers the style for next time.
	 */
	public OutreachResponses.Batch batch(String email, OutreachRequests.BatchRequest request) {
		UUID owner = identity.requireUserId(email);
		EmailStyle style = style(request.style());
		if (request.useAi() && !request.consent()) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Consent required",
					"Confirm what may be shared before using AI.");
		}
		List<UUID> jobIds = List.copyOf(new LinkedHashSet<>(request.jobIds()));
		if (jobIds.size() > batchMax) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Too many listings",
					"Choose up to " + batchMax + " listings at a time.");
		}
		if (!factsReader.ready(owner)) {
			throw new ApiException(409, ErrorCodes.CONFLICT, "Resume facts required",
					"Confirm your resume details before drafting.");
		}
		profiles.saveOutreachStyle(owner, style.name());

		UUID batchId = UUID.randomUUID();
		Instant consentAt = request.useAi() ? clock.instant() : null;
		List<OutreachResponses.Queued> queued = new ArrayList<>();
		List<OutreachResponses.Skipped> skipped = new ArrayList<>();
		boolean outOfCredits = false;
		for (UUID jobId : jobIds) {
			if (outOfCredits) {
				skipped.add(new OutreachResponses.Skipped(jobId, "NO_CREDITS"));
				continue;
			}
			try {
				jobs.get(jobId, owner);
			}
			catch (ApiException unavailable) {
				skipped.add(new OutreachResponses.Skipped(jobId, "UNAVAILABLE"));
				continue;
			}
			try {
				UUID draftId = transactions.execute(status -> queue(owner, jobId, style, batchId, consentAt));
				if (draftId == null) skipped.add(alreadyDrafted(owner, jobId));
				else queued.add(new OutreachResponses.Queued(jobId, draftId));
			}
			catch (DuplicateKeyException alreadyQueued) {
				skipped.add(alreadyDrafted(owner, jobId));
			}
			catch (ApiException exception) {
				if (!ErrorCodes.INSUFFICIENT_CREDITS.equals(exception.code())) throw exception;
				outOfCredits = true;
				skipped.add(new OutreachResponses.Skipped(jobId, "NO_CREDITS"));
			}
		}
		log.info("Outreach batch queued (batchId={}, queued={}, skipped={})", batchId, queued.size(), skipped.size());
		return new OutreachResponses.Batch(batchId, queued, skipped);
	}

	/**
	 * Starts the address search for listings the candidate is about to draft for. Reading an employer's site is the
	 * slowest part of a draft, and choosing a style takes a few seconds. The draft runs its own search either way; it
	 * then finds the site already read.
	 */
	public void prepare(String email, List<UUID> jobIds) {
		prefetch.prepare(identity.requireUserId(email), jobIds.stream().distinct().limit(batchMax).toList());
	}

	/** The skip for a listing that already has a styled email, naming that email so the candidate can open it. */
	private OutreachResponses.Skipped alreadyDrafted(UUID owner, UUID jobId) {
		return new OutreachResponses.Skipped(jobId, "ALREADY_DRAFTED",
				store.styledForJob(owner, jobId).map(DraftStore.Row::id).orElse(null));
	}

	/** Returns the draft queued, or null when the listing already has a styled email that didn't fail. */
	private UUID queue(UUID owner, UUID jobId, EmailStyle style, UUID batchId, Instant consentAt) {
		Optional<DraftStore.Row> existing = store.styledForJob(owner, jobId);
		UUID id;
		if (existing.isPresent()) {
			DraftStore.Row row = store.lock(existing.get().id()).orElseThrow();
			if (!DraftStatus.FAILED.name().equals(row.status())) return null;
			id = row.id();
			var reservation = credits.reserve(owner, id, "Outreach draft", "draft:" + id + ":" + UUID.randomUUID(), hold);
			store.requeue(id, style.name(), batchId, reservation.id(), consentAt);
		}
		else {
			id = UUID.randomUUID();
			var reservation = credits.reserve(owner, id, "Outreach draft", "draft:" + id, hold);
			store.insertQueued(id, owner, jobId, style.name(), batchId, consentAt, reservation.id(),
					StyledDraftWriter.PROMPT_VERSION);
		}
		enqueue(id);
		publish(id);
		return id;
	}

	void enqueue(UUID draftId) {
		tasks.enqueue(TASK, draftId.toString(), Map.of("draft", draftId.toString()), Duration.ZERO, 3);
	}

	/**
	 * The background work for one draft. Safe to run again after a crash: each step starts from the state the draft
	 * is in, and a draft that was removed or finished is left alone.
	 */
	public void process(UUID draftId) {
		DraftStore.Row row = transactions.execute(status -> start(draftId));
		if (row == null) return;
		try {
			if (row.aiConsentAt() == null) fromTemplate(row);
			else withAi(row);
		}
		catch (ApiException gone) {
			if (gone.status() != 404) throw gone;
			failNow(draftId, "LISTING_GONE", "This listing is no longer available, so the credit was handed back.");
		}
	}

	/**
	 * A template is written at once, so its text is shown before the address search, which can take many seconds when
	 * the employer's site hasn't been read yet. Only the greeting depends on who is found.
	 */
	private void fromTemplate(DraftStore.Row row) {
		var facts = factsReader.read(row.userId(), row.jobId(), null);
		DraftStore.Written written = writer.write(row.userId(), EmailStyle.valueOf(row.style()), facts, false,
				StyledDraftWriter.Progress.NONE);
		if (!Boolean.TRUE.equals(transactions.execute(status -> preview(row.id(), written)))) return;

		ContactDiscoveryService.ContactView best = discovery.discover(row.jobId(), ContactDiscoveryService.Trigger.TASK).best();
		DraftStore.Written addressed = best == null ? written : new DraftStore.Written(written.subject(),
				StyledTemplates.regreet(written.content(), facts.company(), best.name()), written.generator(), written.model(),
				written.promptVersion(), written.notice());
		transactions.executeWithoutResult(status -> finish(row.id(), best, addressed));
	}

	/** The model writes once the address is known, streaming its text to the candidate's open pages. */
	private void withAi(DraftStore.Row row) {
		UUID draftId = row.id();
		UUID owner = row.userId();
		ContactDiscoveryService.ContactView best = discovery.discover(row.jobId(), ContactDiscoveryService.Trigger.TASK).best();
		if (!Boolean.TRUE.equals(transactions.execute(status -> step(draftId, DraftStatus.FINDING_CONTACT,
				DraftStatus.DRAFTING)))) {
			return;
		}
		var facts = factsReader.read(owner, row.jobId(), best == null ? null : best.name());
		DraftStore.Written written = writer.write(owner, EmailStyle.valueOf(row.style()), facts, true,
				new StyledDraftWriter.Progress() {
					@Override
					public void text(String chunk) {
						stream.delta(owner, draftId, chunk);
					}

					@Override
					public void restart() {
						stream.reset(owner, draftId);
					}
				});
		transactions.executeWithoutResult(status -> finish(draftId, best, written));
	}

	private DraftStore.Row start(UUID draftId) {
		Optional<DraftStore.Row> locked = store.lock(draftId);
		if (locked.isEmpty() || !DraftStatus.valueOf(locked.get().status()).inProgress()) return null;
		DraftStore.Row row = locked.get();
		if (row.reservationId() == null || !credits.extend(row.reservationId(), hold)) {
			fail(row, "TIMED_OUT", "This took too long, so the credit was handed back. Try again.");
			return null;
		}
		if (DraftStatus.QUEUED.name().equals(row.status())) {
			store.moveTo(draftId, DraftStatus.FINDING_CONTACT.name());
			publish(draftId);
		}
		return row;
	}

	/** Moves an in-progress draft on; false when it was removed or finished meanwhile. */
	private boolean step(UUID draftId, DraftStatus from, DraftStatus to) {
		Optional<DraftStore.Row> locked = store.lock(draftId);
		if (locked.isEmpty() || !DraftStatus.valueOf(locked.get().status()).inProgress()) return false;
		if (from.name().equals(locked.get().status())) {
			store.moveTo(draftId, to.name());
			publish(draftId);
		}
		return true;
	}

	/** Stores the text of a draft still in progress; false when it was removed or finished meanwhile. */
	private boolean preview(UUID draftId, DraftStore.Written written) {
		Optional<DraftStore.Row> locked = store.lock(draftId);
		if (locked.isEmpty() || !DraftStatus.valueOf(locked.get().status()).inProgress()) return false;
		store.preview(draftId, written);
		publish(draftId);
		return true;
	}

	private void finish(UUID draftId, ContactDiscoveryService.ContactView best, DraftStore.Written written) {
		Optional<DraftStore.Row> locked = store.lock(draftId);
		if (locked.isEmpty() || !DraftStatus.valueOf(locked.get().status()).inProgress()) return;
		DraftStore.Row row = locked.get();
		boolean usable = best != null && !addresses.suppressed(EmailHash.of(best.email()));
		if (usable) {
			store.recipient(draftId, new DraftStore.Recipient(best.id(), best.email(), EmailHash.of(best.email()), best.name(),
					best.role(), best.source(), best.sourceUrl(), BigDecimal.valueOf(best.confidence())));
			store.finish(draftId, DraftStatus.READY.name(), written, null);
			credits.commit(row.reservationId());
			events.record(row.userId(), ProductEvents.Name.DRAFT_CREATED);
		}
		else {
			String notice = written.notice() == null ? NO_CONTACT_NOTICE : NO_CONTACT_NOTICE + " " + written.notice();
			store.finish(draftId, DraftStatus.NEEDS_USER.name(), new DraftStore.Written(written.subject(), written.content(),
					written.generator(), written.model(), written.promptVersion(), notice), "NO_CONTACT");
			credits.release(row.reservationId(), "NO_CONTACT");
		}
		publish(draftId);
	}

	private void failNow(UUID draftId, String code, String notice) {
		transactions.executeWithoutResult(status -> store.lock(draftId)
				.filter(row -> DraftStatus.valueOf(row.status()).inProgress())
				.ifPresent(row -> fail(row, code, notice)));
	}

	/** Hands the credit back and marks the draft failed. Runs in the caller's transaction, after {@code lock}. */
	private void fail(DraftStore.Row row, String code, String notice) {
		if (row.reservationId() != null) credits.release(row.reservationId(), code);
		store.fail(row.id(), code, notice);
		publish(row.id());
	}

	/** Drafts whose background work stopped without finishing (it ran out of attempts, or nothing is left to run). */
	@Scheduled(fixedDelayString = "${lumio.outreach.sweep-delay-ms:60000}",
			initialDelayString = "${lumio.outreach.sweep-delay-ms:60000}")
	public void sweep() {
		try {
			for (UUID id : store.stalled(clock.instant().minus(stuck), 50)) {
				if (tasks.outstanding(TASK, id.toString())) continue;
				failNow(id, "STALLED", "Something went wrong while preparing this draft, so the credit was handed back. "
						+ "Try again.");
			}
		}
		catch (RuntimeException exception) {
			log.error("Outreach draft sweep failed ({})", exception.getClass().getName());
		}
	}

	private void publish(UUID draftId) {
		store.find(draftId).ifPresent(row -> stream.draft(row.userId(), views.view(row)));
	}

	static EmailStyle style(String value) {
		return EmailStyle.parse(value).orElseThrow(() -> new ApiException(400, ErrorCodes.VALIDATION_FAILED,
				"Invalid style", "Choose one of the email styles."));
	}
}
