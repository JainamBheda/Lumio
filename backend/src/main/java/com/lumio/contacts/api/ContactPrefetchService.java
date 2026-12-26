package com.lumio.contacts.api;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.lumio.common.events.MatchesRefreshed;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.contacts.infrastructure.ContactStore;
import com.lumio.jobs.api.JobPostingFacts;

/**
 * Runs the published-only contact search ahead of time for a candidate's best matches, so Apply Jobs can offer
 * Draft email only where an address is known. Same search, same rules as a draft's: nothing is guessed, sites are
 * read politely and cached per employer.
 *
 * <p>A refresh queues one {@value #TASK} task per candidate; that task queues a search for each of the best
 * {@code lumio.contacts.prefetch.top} matches whose employer has no usable address yet and that wasn't searched in
 * the last {@link #SEARCHED_RECENTLY}.
 *
 * <p>{@link #prepare} does the same for listings the candidate is about to draft emails for.
 */
@Service
public class ContactPrefetchService {

	public static final String TASK = "CONTACT_PREFETCH";
	static final Duration SEARCHED_RECENTLY = Duration.ofDays(14);
	static final Duration EMPLOYER_AGAIN = Duration.ofDays(30);
	private static final int MAX_TOP = 200;
	/** With this many searches waiting, one more wouldn't start in time to help, so it is left to the draft. */
	private static final int QUEUE_FULL = 10;

	private final JobPostingFacts postings;
	private final ContactStore store;
	private final TaskQueue tasks;
	private final int top;
	private final int employers;

	public ContactPrefetchService(JobPostingFacts postings, ContactStore store, TaskQueue tasks,
			@Value("${lumio.contacts.prefetch.top:50}") int top,
			@Value("${lumio.contacts.prefetch.employers:20}") int employers) {
		this.employers = Math.max(0, Math.min(MAX_TOP, employers));
		this.postings = postings;
		this.store = store;
		this.tasks = tasks;
		this.top = Math.max(0, Math.min(MAX_TOP, top));
	}

	/** Queued with the refresh itself, so a rolled-back refresh queues nothing. */
	@EventListener
	public void matchesRefreshed(MatchesRefreshed event) {
		if (top == 0) return;
		tasks.enqueue(TASK, event.userId().toString(), Map.of("user", event.userId().toString()), Duration.ZERO, 2);
	}

	/** Queues searches for the candidate's best matches that need one; returns how many were queued. */
	public int prefetch(UUID user) {
		if (top == 0) return 0;
		return queue(user, postings.topMatches(user, top));
	}

	/**
	 * Works through every employer with open public listings, {@code lumio.contacts.prefetch.employers} at a time, so an
	 * address is known before anyone's matches ask for it. An employer is searched once in {@link #EMPLOYER_AGAIN}, and
	 * once more as soon as its job board hasn't been read for its website yet. Returns how many were queued.
	 */
	@Scheduled(initialDelayString = "${lumio.contacts.prefetch.employers-initial-delay-ms:180000}",
			fixedDelayString = "${lumio.contacts.prefetch.employers-delay-ms:600000}")
	public int searchEmployers() {
		// The ones queued last time go first; a queue that isn't moving is not made longer.
		if (employers == 0 || tasks.outstanding(ContactDiscoveryService.TASK) >= QUEUE_FULL) return 0;
		int queued = 0;
		for (var next : postings.employersExcept(store.searchedEmployers(Instant.now().minus(EMPLOYER_AGAIN)), employers)) {
			if (tasks.enqueue(ContactDiscoveryService.TASK, next.jobId().toString(),
					Map.of("job", next.jobId().toString(), "trigger", "PREFETCH"), Duration.ZERO, 2)) {
				queued++;
			}
		}
		return queued;
	}

	/**
	 * Starts the search for listings the candidate is choosing an email style for, so it is done, or well under way,
	 * when they confirm. Only listings they may see; returns how many were queued.
	 */
	public int prepare(UUID user, List<UUID> jobIds) {
		if (top == 0 || tasks.outstanding(ContactDiscoveryService.TASK) >= QUEUE_FULL) return 0;
		return queue(user, postings.openListings(user, jobIds));
	}

	private int queue(UUID user, List<JobPostingFacts.Match> listings) {
		if (listings.isEmpty()) return 0;
		Set<UUID> known = store.companiesWithContact(listings.stream().map(JobPostingFacts.Match::companyId).distinct().toList(),
				user);
		Set<UUID> searched = store.searchedSince(listings.stream().map(JobPostingFacts.Match::jobId).toList(),
				Instant.now().minus(SEARCHED_RECENTLY));
		int queued = 0;
		for (JobPostingFacts.Match match : listings) {
			if (known.contains(match.companyId()) || searched.contains(match.jobId())) continue;
			if (tasks.enqueue(ContactDiscoveryService.TASK, match.jobId().toString(),
					Map.of("job", match.jobId().toString(), "trigger", "PREFETCH"), Duration.ZERO, 2)) {
				queued++;
			}
		}
		return queued;
	}
}
