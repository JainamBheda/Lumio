package com.lumio.jobs.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Remembers, in this process's memory only, how listings scored for the candidates searching at the moment, so
 * changing a filter or a page doesn't score every listing again. A score is used only for the same facts, scorer and
 * listing content it was worked out from. It holds no names or CV text, and a candidate who stops searching is
 * forgotten after {@link #IDLE}, or sooner when more than {@code lumio.matching.search-cache-candidates} are searching.
 */
@Component
class SearchScores {

	static final Duration IDLE = Duration.ofMinutes(30);
	/** Scores kept per candidate; past it (listings closed since) the candidate's are worked out afresh. */
	private static final int MAX_LISTINGS = 40_000;

	/** {@code analysedAt} identifies the listing content that was scored; null means it can't be kept. */
	record Score(String eligibility, Integer score, boolean outsideTitles, Long analysedAt) { }

	private final Clock clock;
	private final int candidates;
	private final Map<UUID, Known> byCandidate = new LinkedHashMap<>(16, 0.75f, true);

	SearchScores(Clock clock, @Value("${lumio.matching.search-cache-candidates:40}") int candidates) {
		this.clock = clock;
		this.candidates = Math.max(1, candidates);
	}

	/** What is known for the candidate; {@code basis} stands for their facts and the scorer, and a new one starts over. */
	synchronized Known of(UUID candidate, String basis) {
		Instant now = clock.instant();
		byCandidate.values().removeIf(known -> known.usedAt.isBefore(now.minus(IDLE)));
		Known known = byCandidate.get(candidate);
		if (known == null || !known.basis.equals(basis) || known.scores.size() > MAX_LISTINGS) {
			known = new Known(basis);
			byCandidate.put(candidate, known);
		}
		known.usedAt = now;
		var oldest = byCandidate.keySet().iterator();
		while (byCandidate.size() > candidates) {
			oldest.next();
			oldest.remove();
		}
		return known;
	}

	static final class Known {

		private final String basis;
		private final Map<UUID, Score> scores = new ConcurrentHashMap<>();
		private Instant usedAt;

		private Known(String basis) {
			this.basis = basis;
		}

		/** The listing's score, or null when it isn't known for this content. */
		Score get(UUID listing, Long analysedAt) {
			if (analysedAt == null) return null;
			Score score = scores.get(listing);
			return score != null && analysedAt.equals(score.analysedAt()) ? score : null;
		}

		void put(UUID listing, Score score) {
			if (score.analysedAt() != null) scores.put(listing, score);
		}
	}
}
