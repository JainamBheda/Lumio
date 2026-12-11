package com.lumio.jobs.api;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.jobs.domain.AtsLinks;
import com.lumio.jobs.domain.IndiaLocations;
import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.infrastructure.CommonCrawlIndex;
import com.lumio.jobs.infrastructure.JobIngestionService;
import com.lumio.jobs.infrastructure.JobSourceAdapter;
import com.lumio.jobs.infrastructure.ProviderException;

/**
 * Finds job boards with openings in India from the Common Crawl URL index, when an operator starts a run. For each
 * chosen provider it reads one page of captured addresses, picks out board identifiers, reads a capped number of
 * boards it hasn't checked recently and adds those with at least one listing in India, or remote and open to India, as
 * pending sources. Adding a source never approves it: approval stays with a person, or with the operator's
 * {@code LUMIO_JOB_APPROVED_PROVIDERS} setting for that provider. A run can also re-check sources whose board keeps
 * answering 404 and disable those that are gone.
 */
@Service
public class BoardCrawlService {

	public static final String TASK = "BOARD_CRAWL";
	public static final String ACTOR = "system:board-crawl";
	private static final Logger log = LoggerFactory.getLogger(BoardCrawlService.class);
	private static final Duration STALE_RUN = Duration.ofHours(3);
	private static final int DEAD_AFTER_FAILURES = 3;
	private static final int MAX_REVALIDATIONS = 50;

	/** What the index is asked for, per provider. */
	static final Map<JobSourceType, List<String>> PATTERNS = patterns();

	private final JdbcTemplate jdbc;
	private final TaskQueue tasks;
	private final CommonCrawlIndex index;
	private final JobIngestionService ingestion;
	private final JobSourceOperationsService operations;
	private final int indexRecords;
	private final int maxChecks;
	private final int maxAdded;
	private final Duration recheckAfter;

	public BoardCrawlService(JdbcTemplate jdbc, TaskQueue tasks, CommonCrawlIndex index, JobIngestionService ingestion,
			JobSourceOperationsService operations,
			@Value("${lumio.jobs.board-crawl.index-records:3000}") int indexRecords,
			@Value("${lumio.jobs.board-crawl.max-checks:40}") int maxChecks,
			@Value("${lumio.jobs.board-crawl.max-added:20}") int maxAdded,
			@Value("${lumio.jobs.board-crawl.recheck-days:30}") int recheckDays) {
		this.jdbc = jdbc;
		this.tasks = tasks;
		this.index = index;
		this.ingestion = ingestion;
		this.operations = operations;
		this.indexRecords = Math.max(10, Math.min(20_000, indexRecords));
		this.maxChecks = Math.max(1, Math.min(500, maxChecks));
		this.maxAdded = Math.max(1, Math.min(200, maxAdded));
		this.recheckAfter = Duration.ofDays(Math.max(1, recheckDays));
	}

	public record StartRequest(List<String> providers, Boolean revalidate) { }

	public record Run(UUID id, String requestedBy, List<String> providers, boolean revalidate, String status, String indexId,
			int urlsRead, int boardsFound, int boardsChecked, int sourcesAdded, int sourcesDisabled, String notes, String error,
			Instant createdAt, Instant startedAt, Instant completedAt) { }

	public record Checked(String provider, String boardId, String outcome, Integer listings, Integer indiaListings,
			String detail, Instant checkedAt) { }

	public record Overview(List<Run> runs, List<Checked> recent, Map<String, Long> outcomes, Limits limits) { }

	public record Limits(int indexRecords, int maxChecks, int maxAdded, int recheckDays) { }

	/** Queues a run. Only one run waits or runs at a time. */
	public Run start(String actor, StartRequest request) {
		Set<JobSourceType> providers = providers(request == null ? null : request.providers());
		boolean revalidate = request != null && Boolean.TRUE.equals(request.revalidate());
		failStaleRuns();
		UUID id = UUID.randomUUID();
		try {
			jdbc.update("INSERT INTO board_crawl_runs(id,requested_by,providers,revalidate,status) VALUES (?,?,?::text[],?,'QUEUED')",
					id, actor, "{" + String.join(",", providers.stream().map(Enum::name).toList()) + "}", revalidate);
		}
		catch (DuplicateKeyException exception) {
			throw new ApiException(409, ErrorCodes.CONFLICT, "Run in progress", "A board search is already waiting or running.");
		}
		tasks.enqueue(TASK, id.toString(), Map.of("run", id.toString()), Duration.ZERO, 1);
		return run(id);
	}

	public Overview overview() {
		List<Run> runs = jdbc.query("SELECT * FROM board_crawl_runs ORDER BY created_at DESC LIMIT 10", (rs, n) -> run(rs));
		List<Checked> recent = jdbc.query("SELECT provider,board_id,outcome,listings,india_listings,detail,checked_at "
				+ "FROM board_crawl_candidates ORDER BY checked_at DESC LIMIT 60", (rs, n) -> new Checked(rs.getString(1),
						rs.getString(2), rs.getString(3), (Integer) rs.getObject(4), (Integer) rs.getObject(5), rs.getString(6),
						rs.getTimestamp(7).toInstant()));
		Map<String, Long> outcomes = new LinkedHashMap<>();
		jdbc.query("SELECT outcome, count(*) FROM board_crawl_candidates GROUP BY outcome ORDER BY outcome",
				rs -> { outcomes.put(rs.getString(1), rs.getLong(2)); });
		return new Overview(runs, recent, outcomes, new Limits(indexRecords, maxChecks, maxAdded, (int) recheckAfter.toDays()));
	}

	/** Runs a queued run; called by the background task. A run that already finished is left alone. */
	public void execute(UUID runId) {
		int claimed = jdbc.update("UPDATE board_crawl_runs SET status='RUNNING', started_at=now() WHERE id=? AND status='QUEUED'", runId);
		if (claimed == 0) return;
		Run run = run(runId);
		Counts counts = new Counts();
		List<String> notes = new ArrayList<>();
		try {
			Set<JobSourceType> providers = providers(run.providers());
			CommonCrawlIndex.Crawl crawl = index.latest();
			jdbc.update("UPDATE board_crawl_runs SET index_id=? WHERE id=?", crawl.id(), runId);
			List<AtsLinks.Board> boards = boards(crawl, providers, counts, notes);
			counts.found = boards.size();
			checkBoards(runId, boards, counts, notes);
			if (run.revalidate()) revalidate(runId, providers, counts, notes);
			finish(runId, "COMPLETED", counts, notes, null);
		}
		catch (RuntimeException exception) {
			String code = exception instanceof ProviderException ? exception.getMessage() : exception.getClass().getSimpleName();
			log.warn("Board search run failed (runId={}, failure={})", runId, code);
			finish(runId, "FAILED", counts, notes, "The run stopped: " + code);
		}
	}

	private List<AtsLinks.Board> boards(CommonCrawlIndex.Crawl crawl, Set<JobSourceType> providers, Counts counts,
			List<String> notes) {
		Set<AtsLinks.Board> boards = new LinkedHashSet<>();
		for (JobSourceType provider : providers) {
			int before = boards.size();
			for (String pattern : PATTERNS.get(provider)) {
				try {
					List<String> urls = index.urls(crawl, pattern, indexRecords);
					counts.urls += urls.size();
					for (String url : urls) {
						AtsLinks.find(url).stream().filter(board -> board.provider() == provider).forEach(boards::add);
					}
				}
				catch (ProviderException exception) {
					notes.add("The index didn't answer for " + pattern + " (" + exception.getMessage() + ").");
				}
			}
			int sampled = boards.size() - before;
			notes.add(label(provider) + ": " + sampled + (sampled == 1 ? " board" : " boards") + " in the index sample.");
		}
		return new ArrayList<>(boards);
	}

	private void checkBoards(UUID runId, List<AtsLinks.Board> boards, Counts counts, List<String> notes) {
		Set<String> configured = new java.util.HashSet<>(jdbc.queryForList(
				"SELECT provider || ':' || lower(board_id) FROM job_sources WHERE provider <> 'USER_SUBMITTED'", String.class));
		Set<String> recent = new java.util.HashSet<>(jdbc.queryForList(
				"SELECT provider || ':' || lower(board_id) FROM board_crawl_candidates WHERE checked_at > ?", String.class,
				Timestamp.from(Instant.now().minus(recheckAfter))));
		List<AtsLinks.Board> fresh = new ArrayList<>();
		int known = 0;
		for (AtsLinks.Board board : boards) {
			String key = board.provider().name() + ":" + board.boardId().toLowerCase(Locale.ROOT);
			if (configured.contains(key)) known++;
			else if (!recent.contains(key)) fresh.add(board);
		}
		if (known > 0) notes.add(known == 1 ? "1 board is already a source." : known + " boards are already sources.");
		Collections.shuffle(fresh);
		for (AtsLinks.Board board : fresh) {
			if (counts.checked >= maxChecks) {
				notes.add("Stopped after " + maxChecks + " board checks (LUMIO_BOARD_CRAWL_MAX_CHECKS).");
				break;
			}
			if (counts.added >= maxAdded) {
				notes.add("Stopped after adding " + maxAdded + " sources (LUMIO_BOARD_CRAWL_MAX_ADDED).");
				break;
			}
			counts.checked++;
			check(runId, board, counts);
		}
	}

	private void check(UUID runId, AtsLinks.Board board, Counts counts) {
		JobSourceAdapter.Fetched fetched;
		try {
			fetched = ingestion.preview(board.provider(), board.boardId(), true);
		}
		catch (RuntimeException exception) {
			String code = exception instanceof ProviderException ? exception.getMessage() : exception.getClass().getSimpleName();
			record(runId, board, "FAILED", null, null, BoardDiscoveryService.explain(code));
			return;
		}
		int listings = fetched.listings().size();
		int india = (int) fetched.listings().stream()
				.filter(listing -> IndiaLocations.openToIndia(listing.location(), listing.workMode())).count();
		if (listings == 0) {
			record(runId, board, "EMPTY", 0, 0, "No open listings.");
			return;
		}
		if (india == 0) {
			record(runId, board, "NO_INDIA", listings, 0, "No listing in India or remote and open to India.");
			return;
		}
		boolean named = fetched.employer() != null && !fetched.employer().isBlank();
		String company = named ? clip(fetched.employer().strip(), 200) : companyFromBoard(board);
		try {
			var source = operations.create(ACTOR, new JobSourceOperationsService.SourceRequest(company,
					board.provider().name(), board.boardId(), AtsLinks.boardPage(board.provider(), board.boardId()), null, null,
					true, null, null));
			operations.record(ACTOR, source.id(), "DISCOVERED", "Found through the Common Crawl index; " + india + " of "
					+ listings + " listings in India or open to India. Company name "
					+ (named ? "as the provider gives it." : "taken from the board identifier: check it before approving."));
			counts.added++;
			record(runId, board, "ADDED", listings, india, named ? null : "Company name taken from the board identifier.");
		}
		catch (ApiException exception) {
			record(runId, board, exception.status() == 409 ? "EXISTS" : "FAILED", listings, india, exception.getMessage());
		}
	}

	/** Sources whose board has answered 404 or 410 several times running are read once more and disabled if gone. */
	private void revalidate(UUID runId, Set<JobSourceType> providers, Counts counts, List<String> notes) {
		int checked = 0;
		for (var source : operations.list()) {
			if (checked >= MAX_REVALIDATIONS) break;
			JobSourceType provider = JobSourceType.valueOf(source.provider());
			if (!providers.contains(provider) || !source.enabled() || source.consecutiveFailures() < DEAD_AFTER_FAILURES
					|| !List.of("HTTP_404", "HTTP_410").contains(source.lastError())) {
				continue;
			}
			checked++;
			try {
				ingestion.preview(provider, source.boardId(), source.indiaOnly());
				operations.record(ACTOR, source.id(), "BOARD_RECHECKED", "Answered again; left enabled.");
			}
			catch (ProviderException exception) {
				if (List.of("HTTP_404", "HTTP_410").contains(exception.getMessage())) {
					operations.setEnabled(ACTOR, source.id(), false);
					operations.record(ACTOR, source.id(), "BOARD_GONE", "The board answered " + exception.getMessage()
							+ " again during board search run " + runId + "; disabled.");
					counts.disabled++;
				}
			}
			catch (RuntimeException exception) {
				// Anything else is not evidence that the board is gone.
			}
		}
		notes.add(checked == 0 ? "No source needed a board re-check." : checked + " failing boards re-checked.");
	}

	private void record(UUID runId, AtsLinks.Board board, String outcome, Integer listings, Integer india, String detail) {
		jdbc.update("""
				INSERT INTO board_crawl_candidates(provider,board_id,outcome,listings,india_listings,detail,run_id,checked_at)
				VALUES (?,?,?,?,?,?,?,now())
				ON CONFLICT (provider, board_id) DO UPDATE SET outcome=excluded.outcome, listings=excluded.listings,
				  india_listings=excluded.india_listings, detail=excluded.detail, run_id=excluded.run_id, checked_at=now()
				""", board.provider().name(), clip(board.boardId(), 180), outcome, listings, india, clip(detail, 300), runId);
	}

	private void finish(UUID runId, String status, Counts counts, List<String> notes, String error) {
		jdbc.update("""
				UPDATE board_crawl_runs SET status=?, urls_read=?, boards_found=?, boards_checked=?, sources_added=?,
				  sources_disabled=?, notes=?, error=?, completed_at=now() WHERE id=?
				""", status, counts.urls, counts.found, counts.checked, counts.added, counts.disabled,
				clip(String.join("\n", notes), 4000), clip(error, 300), runId);
	}

	/** A run whose process stopped is marked failed, so a new one can start. */
	private void failStaleRuns() {
		jdbc.update("UPDATE board_crawl_runs SET status='FAILED', error='Stopped without finishing.', completed_at=now() "
				+ "WHERE status IN ('QUEUED','RUNNING') AND coalesce(started_at, created_at) < ?",
				Timestamp.from(Instant.now().minus(STALE_RUN)));
	}

	private Run run(UUID id) {
		return jdbc.query("SELECT * FROM board_crawl_runs WHERE id=?", (rs, n) -> run(rs), id).stream().findFirst()
				.orElseThrow(() -> new ApiException(404, ErrorCodes.NOT_FOUND, "Not found", "Board search run not found."));
	}

	private static Run run(ResultSet rs) throws SQLException {
		Array providers = rs.getArray("providers");
		return new Run(rs.getObject("id", UUID.class), rs.getString("requested_by"),
				providers == null ? List.of() : List.of((String[]) providers.getArray()), rs.getBoolean("revalidate"),
				rs.getString("status"), rs.getString("index_id"), rs.getInt("urls_read"), rs.getInt("boards_found"),
				rs.getInt("boards_checked"), rs.getInt("sources_added"), rs.getInt("sources_disabled"), rs.getString("notes"),
				rs.getString("error"), instant(rs.getTimestamp("created_at")), instant(rs.getTimestamp("started_at")),
				instant(rs.getTimestamp("completed_at")));
	}

	private static Set<JobSourceType> providers(List<String> names) {
		Set<JobSourceType> result = EnumSet.noneOf(JobSourceType.class);
		for (String name : names == null ? List.<String>of() : names) {
			try {
				JobSourceType type = JobSourceType.valueOf(name == null ? "" : name.strip().toUpperCase(Locale.ROOT));
				if (type.discoverable()) result.add(type);
				else throw new IllegalArgumentException();
			}
			catch (IllegalArgumentException exception) {
				throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid provider",
						"Choose applicant tracking systems: Greenhouse, Lever, Ashby, SmartRecruiters, Workable, Recruitee, Personio or Workday.");
			}
		}
		if (result.isEmpty()) {
			throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid provider", "Choose at least one system to search for.");
		}
		return result;
	}

	/** The board identifier as a company name, marked for review. Workday boards use the tenant. */
	private static String companyFromBoard(AtsLinks.Board board) {
		String id = board.boardId();
		if (board.provider() == JobSourceType.WORKDAY) id = id.substring(0, id.indexOf('.'));
		if (board.provider() == JobSourceType.PERSONIO && id.contains(".")) id = id.substring(0, id.indexOf('.'));
		return clip(id, 200);
	}

	private static String label(JobSourceType provider) {
		return switch (provider) {
			case SMARTRECRUITERS -> "SmartRecruiters";
			default -> provider.name().charAt(0) + provider.name().substring(1).toLowerCase(Locale.ROOT);
		};
	}

	private static Map<JobSourceType, List<String>> patterns() {
		Map<JobSourceType, List<String>> patterns = new LinkedHashMap<>();
		patterns.put(JobSourceType.GREENHOUSE, List.of("boards.greenhouse.io/*", "job-boards.greenhouse.io/*"));
		patterns.put(JobSourceType.LEVER, List.of("jobs.lever.co/*"));
		patterns.put(JobSourceType.ASHBY, List.of("jobs.ashbyhq.com/*"));
		patterns.put(JobSourceType.SMARTRECRUITERS, List.of("jobs.smartrecruiters.com/*", "careers.smartrecruiters.com/*"));
		patterns.put(JobSourceType.WORKABLE, List.of("apply.workable.com/*"));
		patterns.put(JobSourceType.RECRUITEE, List.of("*.recruitee.com"));
		patterns.put(JobSourceType.PERSONIO, List.of("*.jobs.personio.de", "*.jobs.personio.com"));
		patterns.put(JobSourceType.WORKDAY, List.of("*.myworkdayjobs.com"));
		return Collections.unmodifiableMap(patterns);
	}

	private static Instant instant(Timestamp value) {
		return value == null ? null : value.toInstant();
	}

	private static String clip(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max);
	}

	private static final class Counts {
		private int urls;
		private int found;
		private int checked;
		private int added;
		private int disabled;
	}
}
