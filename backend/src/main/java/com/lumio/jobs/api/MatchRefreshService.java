package com.lumio.jobs.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.lumio.common.events.CandidateFactsChanged;
import com.lumio.common.events.MatchesRefreshed;
import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.common.skills.SkillCatalog;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.jobs.infrastructure.JobMatchRepository;
import com.lumio.jobs.infrastructure.JobMatchRepository.Row;
import com.lumio.jobs.infrastructure.JobMatchRepository.Scorable;
import com.lumio.jobs.infrastructure.JobRequirementsIndexer;
import com.lumio.matching.api.MatchService;
import com.lumio.profile.api.MatchProfileService;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;

/**
 * Keeps each candidate's Matches list computed ahead of time from the stored analysis of every listing.
 *
 * <p>A full refresh scores every visible listing; it runs when the candidate's facts, the scorer or its settings
 * change, and at least daily. An incremental refresh scores only listings analysed since the last refresh, with a
 * ten-minute overlap for job syncs that committed late. Refreshes of one candidate never overlap.
 */
@Service
public class MatchRefreshService {

	public static final String REFRESH = "MATCH_REFRESH";
	public static final String FANOUT = "MATCH_FANOUT";
	static final Duration FULL_EVERY = Duration.ofHours(24);
	static final Duration OVERLAP = Duration.ofMinutes(10);
	static final int SKILLS_SHOWN = 12;

	public enum Outcome { FULL, INCREMENTAL, CURRENT, NO_ACCOUNT }

	/** What a card needs beyond the score, stored with each match. */
	public record Summary(MatchAssessment.Signals signals, List<String> matchedSkills, List<String> missingSkills,
			String explanation) { }

	private final JobMatchRepository matches;
	private final MatchProfileService profiles;
	private final MatchService matching;
	private final JobRequirementsIndexer indexer;
	private final TaskQueue tasks;
	private final ObjectMapper mapper;
	private final JdbcTemplate jdbc;
	private final TransactionTemplate transaction;
	private final ApplicationEventPublisher events;
	private final int maxStored;
	private final int activeDays;

	public MatchRefreshService(JobMatchRepository matches, MatchProfileService profiles, MatchService matching,
			JobRequirementsIndexer indexer, TaskQueue tasks, ObjectMapper mapper, JdbcTemplate jdbc,
			PlatformTransactionManager transactions, ApplicationEventPublisher events,
			@Value("${lumio.matching.max-stored:2000}") int maxStored,
			@Value("${lumio.matching.active-days:30}") int activeDays) {
		this.events = events;
		this.matches = matches;
		this.profiles = profiles;
		this.matching = matching;
		this.indexer = indexer;
		this.tasks = tasks;
		this.mapper = mapper;
		this.jdbc = jdbc;
		this.transaction = new TransactionTemplate(transactions);
		this.maxStored = Math.max(50, maxStored);
		this.activeDays = Math.max(1, activeDays);
	}

	/**
	 * Brings the candidate's matches up to date. {@code afterSync} also rescans listings analysed shortly before the
	 * last refresh, for syncs whose transaction committed after it read.
	 */
	public Outcome ensureFresh(UUID user, boolean afterSync) {
		return ensureFresh(user, profiles.candidateFacts(user), afterSync);
	}

	/**
	 * Makes the stored matches fit to show to someone waiting for the page. They are computed now only when there are
	 * none yet or they were scored for other facts or by another scorer. When listings were merely added since, or the
	 * daily rescoring is due, the stored list is shown and brought up to date in the background, so a page never waits
	 * for scoring or for a refresh that is already running. Returns whether such an update is on its way.
	 */
	public boolean readyToShow(UUID user, CandidateFacts facts) {
		var state = matches.state(user);
		if (state == null || !profileHash(facts).equals(state.profileHash())
				|| !matching.scoreVersion().equals(state.scoreVersion())) {
			ensureFresh(user, facts, false);
			return false;
		}
		if (state.computedAt().isAfter(Instant.now().minus(FULL_EVERY)) && !matches.hasAnalysesAfter(user, state.refreshedAt())) {
			return false;
		}
		tasks.enqueue(REFRESH, user.toString(), Map.of("user", user.toString(), "reason", "view"));
		return true;
	}

	private Outcome ensureFresh(UUID user, CandidateFacts facts, boolean afterSync) {
		String hash = profileHash(facts);
		return transaction.execute(status -> {
			matches.lock(user);
			if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM users WHERE id=?)", Boolean.class, user))) {
				return Outcome.NO_ACCOUNT;
			}
			var state = matches.state(user);
			Instant now = matches.databaseNow();
			if (state == null || !hash.equals(state.profileHash()) || !matching.scoreVersion().equals(state.scoreVersion())
					|| state.computedAt().isBefore(now.minus(FULL_EVERY))) {
				List<Row> rows = best(score(matches.scorable(user, null, needsText(facts)), facts));
				matches.replaceAll(user, rows, now);
				matches.saveState(user, hash, matching.scoreVersion(), now, now);
				events.publishEvent(new MatchesRefreshed(user));
				return Outcome.FULL;
			}
			if (!afterSync && !matches.hasAnalysesAfter(user, state.refreshedAt())) return Outcome.CURRENT;
			List<Scorable> changed = matches.scorable(user, state.refreshedAt().minus(OVERLAP), needsText(facts));
			List<Row> rows = score(changed, facts);
			var kept = rows.stream().map(Row::jobId).collect(java.util.stream.Collectors.toSet());
			matches.upsert(user, rows, now);
			matches.remove(user, changed.stream().map(Scorable::id).filter(id -> !kept.contains(id)).toList());
			matches.prune(user, maxStored);
			matches.saveState(user, hash, matching.scoreVersion(), state.computedAt(), now);
			if (!rows.isEmpty()) events.publishEvent(new MatchesRefreshed(user));
			return Outcome.INCREMENTAL;
		});
	}

	/** Scores one listing the candidate may see, from its stored analysis; null if it has none yet. */
	public MatchAssessment assess(CandidateFacts facts, String analysisJson, String title, String location,
			String workMode, String employmentType, String description) {
		if (analysisJson == null) return null;
		var requirements = indexer.read(analysisJson)
				.requirements(title, location, workMode, employmentType, description);
		return matching.evaluate(requirements, facts);
	}

	public String summary(MatchAssessment fit) {
		return mapper.writeValueAsString(new Summary(fit.signals(),
				fit.matchedSkills().stream().limit(SKILLS_SHOWN).toList(),
				fit.missingSkills().stream().limit(SKILLS_SHOWN).toList(), fit.explanation()));
	}

	public Summary readSummary(String json) {
		return json == null ? null : mapper.readValue(json, Summary.class);
	}

	/** The skill text check reads a listing's description only for skills outside the catalog. */
	static boolean needsText(CandidateFacts facts) {
		return facts.listedSkills().stream().anyMatch(skill -> SkillCatalog.find(skill).isEmpty());
	}

	/** A match is stored only when it earns a label: Fair or better and within the candidate's target titles. */
	private List<Row> score(List<Scorable> jobs, CandidateFacts facts) {
		List<Row> rows = new ArrayList<>();
		for (Scorable job : jobs) {
			MatchAssessment fit = assess(facts, job.analysis(), job.title(), job.location(), job.workMode(),
					job.employmentType(), job.description());
			if (fit == null || fit.label() == null || fit.score() == null) continue;
			rows.add(new Row(job.id(), fit.score(), fit.label(), fit.eligibility(), summary(fit), fit.scoreVersion()));
		}
		return rows;
	}

	private List<Row> best(List<Row> rows) {
		return rows.stream().sorted(Comparator.comparingInt(Row::score).reversed().thenComparing(Row::jobId))
				.limit(maxStored).toList();
	}

	/** Facts and scorer settings together: when either changes, every stored score may be wrong. */
	String profileHash(CandidateFacts facts) {
		try {
			var digest = MessageDigest.getInstance("SHA-256");
			// Map.copyOf iterates in a different order in every JVM, so map keys are sorted for a stable hash.
			String json = mapper.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).writeValueAsString(facts);
			digest.update(json.getBytes(StandardCharsets.UTF_8));
			digest.update((byte) 0);
			digest.update(matching.settingsFingerprint().getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
		}
	}

	/** Queued with the change itself, so a rolled-back edit queues nothing. */
	@EventListener
	public void candidateFactsChanged(CandidateFactsChanged event) {
		tasks.enqueue(REFRESH, event.userId().toString(), Map.of("user", event.userId().toString(), "reason", "profile"));
	}

	/** After a job sync: one refresh task per candidate who opened Apply Jobs recently. */
	public int fanOut() {
		int queued = 0;
		for (UUID user : matches.activeUsers(activeDays)) {
			if (tasks.enqueue(REFRESH, user.toString(), Map.of("user", user.toString(), "reason", "sync"))) queued++;
		}
		return queued;
	}

	/** Asks for a fan-out shortly, so several syncs finishing together share one. */
	public void jobsChanged() {
		tasks.enqueue(FANOUT, "jobs", Map.of(), Duration.ofSeconds(30), 3);
	}
}
