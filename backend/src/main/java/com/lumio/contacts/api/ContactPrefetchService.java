package com.lumio.contacts.api;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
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
 */
@Service
public class ContactPrefetchService {

	public static final String TASK = "CONTACT_PREFETCH";
	static final Duration SEARCHED_RECENTLY = Duration.ofDays(14);
	private static final int MAX_TOP = 200;

	private final JobPostingFacts postings;
	private final ContactStore store;
	private final TaskQueue tasks;
	private final int top;

	public ContactPrefetchService(JobPostingFacts postings, ContactStore store, TaskQueue tasks,
			@Value("${lumio.contacts.prefetch.top:50}") int top) {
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
		List<JobPostingFacts.Match> best = postings.topMatches(user, top);
		if (best.isEmpty()) return 0;
		Set<UUID> known = store.companiesWithContact(best.stream().map(JobPostingFacts.Match::companyId).distinct().toList(), user);
		Set<UUID> searched = store.searchedSince(best.stream().map(JobPostingFacts.Match::jobId).toList(),
				Instant.now().minus(SEARCHED_RECENTLY));
		int queued = 0;
		for (JobPostingFacts.Match match : best) {
			if (known.contains(match.companyId()) || searched.contains(match.jobId())) continue;
			if (tasks.enqueue(ContactDiscoveryService.TASK, match.jobId().toString(),
					Map.of("job", match.jobId().toString(), "trigger", "PREFETCH"), Duration.ZERO, 2)) {
				queued++;
			}
		}
		return queued;
	}
}
