package com.lumio.jobs.api;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.common.matching.TitleAliases;
import com.lumio.company.api.CompanyDirectoryService;
import com.lumio.company.api.CompanyInfoService;
import com.lumio.jobs.infrastructure.JobMatchRepository;
import com.lumio.jobs.infrastructure.JobMatchRepository.Cursor;
import com.lumio.jobs.infrastructure.JobMatchRepository.Filter;
import com.lumio.jobs.infrastructure.JobMatchRepository.Listed;
import com.lumio.jobs.infrastructure.JobMatchRepository.Order;
import com.lumio.jobs.infrastructure.JobMatchRepository.Tab;
import com.lumio.jobs.infrastructure.JobSourceEntity;
import com.lumio.jobs.infrastructure.JobSourceRepository;
import com.lumio.matching.api.MatchService;
import com.lumio.profile.api.MatchProfileService;

/**
 * The Apply Jobs lists. Matches come from the stored, precomputed scores; Saved and Hidden are scored as they are
 * read, so they include listings below Fair and those that have closed.
 */
@Service
public class MatchListService {

	public static final int MAX_LIMIT = 50;
	public static final int MAX_BULK = 50;
	private static final int ALERT_DAYS = 30;
	private static final String ANY_LEVEL = "ANY";

	private final AccountIdentityService identity;
	private final JobMatchRepository matches;
	private final MatchRefreshService refresh;
	private final MatchProfileService profiles;
	private final MatchService matching;
	private final CompanyDirectoryService companies;
	private final JobSourceRepository sources;
	private final CompanyInfoService info;

	public MatchListService(AccountIdentityService identity, JobMatchRepository matches, MatchRefreshService refresh,
			MatchProfileService profiles, MatchService matching, CompanyDirectoryService companies,
			JobSourceRepository sources, CompanyInfoService info) {
		this.info = info;
		this.identity = identity;
		this.matches = matches;
		this.refresh = refresh;
		this.profiles = profiles;
		this.matching = matching;
		this.companies = companies;
		this.sources = sources;
	}

	/**
	 * {@code withEmail} keeps only listings whose employer has an address Lumio can write to. {@code level} is a job
	 * level, FRESHER or ANY; left out, Matches shows a student or fresher only fresher-friendly listings.
	 */
	public record Query(String tab, String role, String location, String workMode, Integer posted, String level,
			String sort, String cursor, Integer limit, Boolean withEmail) {

		public Query(String tab, String role, String location, String workMode, Integer posted, String level,
				String sort, String cursor, Integer limit) {
			this(tab, role, location, workMode, posted, level, sort, cursor, limit, null);
		}
	}

	/**
	 * {@code label} is STRONG, GOOD or FAIR, or null below Fair or outside the candidate's target titles.
	 * {@code hasContact}: the employer has an address the contact search found (published by the employer or checked
	 * by the Lumio team), so an email can be drafted. It is never called verified. {@code aboveLevel}: Matches leaves
	 * this listing out at the moment because only fresher-friendly ones are shown.
	 */
	public record MatchCard(UUID id, String title, String company, String location, String workMode,
			String employmentType, String level, Instant postedAt, String status, boolean saved, boolean hidden,
			Integer score, String label, String eligibility, MatchAssessment.Signals signals, List<String> matchedSkills,
			List<String> missingSkills, String explanation, String source, String sourceUrl, String applyUrl,
			Instant lastVerifiedAt, UUID companyId, boolean companyLogo, boolean hasContact, boolean aboveLevel) { }

	/** Listings in each tab with the current filters. The level Matches uses on its own never narrows Saved or Hidden. */
	public record Counts(long matches, long saved, long hidden) { }

	/**
	 * What matching has to go on, so the page can say why Matches is empty. {@code defaultLevel} is the level Matches
	 * uses when none is chosen (FRESHER or ANY); {@code aboveLevel} counts the matches left out because only
	 * fresher-friendly ones are shown, so nothing is held back without saying so. {@code unknownTitles} are target
	 * titles Lumio can't tie to a kind of work, usually a slip in typing. {@code updating}: new listings are being
	 * scored in the background, so the list is worth reading again in a few seconds.
	 */
	public record Status(boolean hasSkills, boolean hasTargetTitles, String scoreVersion, String defaultLevel,
			long aboveLevel, List<String> unknownTitles, boolean updating) { }

	public record MatchPage(List<MatchCard> items, String nextCursor, Counts counts, Status status) { }

	public record RefreshResult(String outcome, long matches) { }

	public MatchPage list(String email, Query query) {
		UUID user = identity.requireUserId(email);
		Tab tab = choice(query.tab(), Tab.class, Tab.MATCHES);
		Order order = choice(query.sort(), Order.class, Order.BEST);
		int limit = query.limit() == null ? 20 : query.limit();
		if (limit < 1 || limit > MAX_LIMIT) throw invalid();
		Filter filter = filter(query);
		Cursor after = decode(query.cursor(), tab, order);

		CandidateFacts facts = profiles.candidateFacts(user);
		boolean updating = refresh.readyToShow(user, facts);
		matches.touchViewed(user);
		String defaultLevel = defaultLevel(facts);
		boolean levelChosen = query.level() != null && !query.level().isBlank();
		Filter matchFilter = levelChosen ? filter : filter.withLevel(defaultLevel);
		boolean fresherOnly = JobMatchRepository.FRESHER.equals(matchFilter.level());

		List<Listed> rows = matches.list(user, tab, tab == Tab.MATCHES ? matchFilter : filter, order, after, limit + 1,
				tab != Tab.MATCHES && MatchRefreshService.needsText(facts));
		boolean more = rows.size() > limit;
		List<Listed> page = more ? rows.subList(0, limit) : rows;
		Set<UUID> companyIds = page.stream().map(Listed::companyId).collect(Collectors.toSet());
		Map<UUID, String> names = companies.names(companyIds);
		Set<UUID> logos = info.withLogo(companyIds);
		Map<UUID, String> providers = sources.findAllById(page.stream().map(Listed::sourceId).collect(Collectors.toSet()))
				.stream().collect(Collectors.toMap(JobSourceEntity::id, source -> source.provider().name()));
		List<MatchCard> cards = page.stream().map(row -> card(row, tab, facts, names, providers, logos,
				fresherOnly && !row.fresherFriendly())).toList();
		String next = more ? encode(page.get(page.size() - 1), tab, order) : null;
		var shown = matches.countMatches(user, matchFilter);
		Counts counts = new Counts(shown.shown(), matches.count(user, Tab.SAVED, filter),
				matches.count(user, Tab.HIDDEN, filter));
		long aboveLevel = fresherOnly ? shown.everyLevel() - shown.shown() : 0;
		Status status = new Status(!facts.listedSkills().isEmpty() || !facts.appliedSkills().isEmpty(),
				!facts.targetRoles().isEmpty(), matching.scoreVersion(),
				defaultLevel == null ? ANY_LEVEL : defaultLevel, Math.max(0, aboveLevel),
				facts.targetRoles().stream().filter(title -> !TitleAliases.recognised(title)).toList(), updating);
		return new MatchPage(cards, next, counts, status);
	}

	/**
	 * One listing for an alert email. {@code strong} is a Strong match, otherwise it is Good. {@code credit} is how a job
	 * feed must be credited beside a link to {@code sourceUrl}; null for an employer's own board.
	 */
	public record NewMatch(UUID id, String title, String company, String location, String workMode, String employmentType,
			Instant postedAt, boolean strong, List<String> matchedSkills, List<String> missingSkills, String credit,
			String sourceUrl) { }

	/**
	 * Strong and Good matches Lumio first saw after {@code seenAfter} and posted in the last {@value #ALERT_DAYS} days,
	 * best first: at the level Matches shows this candidate, without what they saved, hid or added themselves. Call
	 * {@link MatchRefreshService#ensureFresh} first.
	 */
	public List<NewMatch> newMatches(UUID user, Instant seenAfter, int limit) {
		Filter filter = new Filter(null, null, null, null, Instant.now().minus(Duration.ofDays(ALERT_DAYS)),
				defaultLevel(profiles.candidateFacts(user)), false);
		List<Listed> rows = matches.newMatches(user, filter, seenAfter, limit);
		Map<UUID, String> names = companies.names(rows.stream().map(Listed::companyId).collect(Collectors.toSet()));
		Map<UUID, JobSourceEntity> from = sources.findAllById(rows.stream().map(Listed::sourceId).collect(Collectors.toSet()))
				.stream().collect(Collectors.toMap(JobSourceEntity::id, source -> source));
		return rows.stream().map(row -> {
			var summary = refresh.readSummary(row.summary());
			JobSourceEntity source = from.get(row.sourceId());
			return new NewMatch(row.id(), row.title(), names.getOrDefault(row.companyId(), "Unknown company"), row.location(),
					row.workMode(), row.employmentType(), row.postedAt(), "STRONG".equals(row.label()),
					summary == null ? List.of() : summary.matchedSkills(), summary == null ? List.of() : summary.missingSkills(),
					source == null ? null : source.provider().credit(), row.sourceUrl());
		}).toList();
	}

	/** Checks for listings added since the last refresh, including those from syncs that committed late. */
	public RefreshResult refresh(String email) {
		UUID user = identity.requireUserId(email);
		var outcome = refresh.ensureFresh(user, true);
		Filter shown = Filter.NONE.withLevel(defaultLevel(profiles.candidateFacts(user)));
		return new RefreshResult(outcome.name(), matches.count(user, Tab.MATCHES, shown));
	}

	/** The level Matches shows until the candidate chooses one; null shows every level. */
	private static String defaultLevel(CandidateFacts facts) {
		return facts.fresher() ? JobMatchRepository.FRESHER : null;
	}

	public void hide(String email, UUID jobId) {
		UUID user = identity.requireUserId(email);
		if (!matches.visible(user, jobId)) throw notFound();
		matches.hide(user, jobId);
	}

	public void unhide(String email, UUID jobId) {
		matches.unhide(identity.requireUserId(email), jobId);
	}

	/** Saves several open listings at once, for "Select top N". Returns how many were newly saved. */
	public int saveAll(String email, List<UUID> jobIds) {
		if (jobIds == null || jobIds.isEmpty() || jobIds.size() > MAX_BULK) throw invalid();
		return matches.saveAll(identity.requireUserId(email), Set.copyOf(jobIds));
	}

	private MatchCard card(Listed row, Tab tab, CandidateFacts facts, Map<UUID, String> names,
			Map<UUID, String> providers, Set<UUID> logos, boolean aboveLevel) {
		Integer score = row.score();
		String label = row.label();
		String eligibility = row.eligibility();
		MatchAssessment.Signals signals;
		List<String> matched;
		List<String> missing;
		String explanation;
		if (tab == Tab.MATCHES) {
			var summary = refresh.readSummary(row.summary());
			signals = summary == null ? null : summary.signals();
			matched = summary == null ? List.of() : summary.matchedSkills();
			missing = summary == null ? List.of() : summary.missingSkills();
			explanation = summary == null ? null : summary.explanation();
		}
		else {
			var fit = refresh.assess(facts, row.analysis(), row.title(), row.location(), row.workMode(),
					row.employmentType(), row.description());
			if (fit == null) fit = MatchAssessment.unavailable(matching.scoreVersion());
			score = fit.score();
			label = fit.label();
			eligibility = fit.eligibility();
			signals = fit.signals();
			matched = fit.matchedSkills().stream().limit(MatchRefreshService.SKILLS_SHOWN).toList();
			missing = fit.missingSkills().stream().limit(MatchRefreshService.SKILLS_SHOWN).toList();
			explanation = fit.explanation();
		}
		return new MatchCard(row.id(), row.title(), names.getOrDefault(row.companyId(), "Unknown company"),
				row.location(), row.workMode(), row.employmentType(), row.level(), row.postedAt(), row.status(),
				row.saved(), tab == Tab.HIDDEN, score, label, eligibility,
				signals == null ? MatchAssessment.Signals.unknown() : signals, matched, missing, explanation,
				providers.getOrDefault(row.sourceId(), "Unknown source"), row.sourceUrl(), row.applyUrl(),
				row.lastVerifiedAt(), row.companyId(), logos.contains(row.companyId()), row.hasContact(),
				aboveLevel);
	}

	private static Filter filter(Query query) {
		String role = text(query.role(), 120);
		TitleAliases.Family family = role == null ? null : TitleAliases.family(role);
		String workMode = query.workMode() == null || query.workMode().isBlank() ? null
				: allowed(query.workMode(), Set.of("ONSITE", "HYBRID", "REMOTE"));
		String level = query.level() == null || query.level().isBlank() ? null
				: allowed(query.level(), Set.of("INTERN", "ENTRY", "JUNIOR", "MID", "SENIOR", JobMatchRepository.FRESHER,
						ANY_LEVEL));
		if (ANY_LEVEL.equals(level)) level = null;
		Instant postedAfter = null;
		if (query.posted() != null) {
			if (!Set.of(1, 7, 30).contains(query.posted())) throw invalid();
			postedAfter = Instant.now().minus(Duration.ofDays(query.posted()));
		}
		return new Filter(role, family == null ? null : family.name(), text(query.location(), 120), workMode,
				postedAfter, level, Boolean.TRUE.equals(query.withEmail()));
	}

	/** Opaque to clients: the sort key and id of the last row of the previous page. */
	static String encode(Listed row, Tab tab, Order order) {
		String value;
		if (tab == Tab.MATCHES && order == Order.BEST) value = "B|" + row.score() + "|" + row.id();
		else {
			Instant at = tab == Tab.MATCHES ? row.postedAt() : row.listedAt();
			long micros = Math.multiplyExact(at.getEpochSecond(), 1_000_000L) + at.getNano() / 1_000;
			value = "T|" + micros + "|" + row.id();
		}
		return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
	}

	static Cursor decode(String cursor, Tab tab, Order order) {
		if (cursor == null || cursor.isBlank()) return null;
		try {
			String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\\|", 3);
			UUID id = UUID.fromString(parts[2]);
			boolean best = tab == Tab.MATCHES && order == Order.BEST;
			if (best != parts[0].equals("B") || parts.length != 3) throw invalid();
			if (best) return new Cursor(Integer.parseInt(parts[1]), null, id);
			long micros = Long.parseLong(parts[1]);
			return new Cursor(null, Instant.ofEpochSecond(Math.floorDiv(micros, 1_000_000L),
					Math.floorMod(micros, 1_000_000L) * 1_000), id);
		}
		catch (IllegalArgumentException | ArrayIndexOutOfBoundsException exception) {
			throw invalid();
		}
	}

	private static <E extends Enum<E>> E choice(String value, Class<E> type, E fallback) {
		if (value == null || value.isBlank()) return fallback;
		try {
			return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
		}
		catch (IllegalArgumentException exception) {
			throw invalid();
		}
	}

	private static String allowed(String value, Set<String> options) {
		String normalized = value.strip().toUpperCase(Locale.ROOT);
		if (!options.contains(normalized)) throw invalid();
		return normalized;
	}

	private static String text(String value, int max) {
		if (value == null || value.isBlank()) return null;
		if (value.strip().length() > max) throw invalid();
		return value.strip();
	}

	private static ApiException invalid() {
		return new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid request", "Check the filters and try again.");
	}

	private static ApiException notFound() {
		return new ApiException(404, ErrorCodes.NOT_FOUND, "Job not found", "The requested job is unavailable.");
	}
}
