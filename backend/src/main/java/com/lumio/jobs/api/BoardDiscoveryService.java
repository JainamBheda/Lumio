package com.lumio.jobs.api;

import java.net.URI;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.jobs.domain.AtsLinks;
import com.lumio.jobs.domain.IndiaLocations;
import com.lumio.jobs.domain.JobSourceType;
import com.lumio.jobs.infrastructure.JobSourceAdapter;
import com.lumio.jobs.infrastructure.ProviderException;
import com.lumio.jobs.infrastructure.WebPageFetcher;

/**
 * Works out where a company's openings can be read from its careers page: a
 * Greenhouse, Lever or Ashby board linked from it, or the page's own structured
 * job data. Each candidate is checked with one read of the board; nothing is stored.
 */
@Service
public class BoardDiscoveryService {

	private static final Logger log = LoggerFactory.getLogger(BoardDiscoveryService.class);
	private static final int MAX_BOARDS = 5;

	private final WebPageFetcher fetcher;
	private final Map<JobSourceType, JobSourceAdapter> adapters = new EnumMap<>(JobSourceType.class);

	public BoardDiscoveryService(WebPageFetcher fetcher, List<JobSourceAdapter> adapters) {
		this.fetcher = fetcher;
		adapters.forEach(adapter -> this.adapters.put(adapter.type(), adapter));
	}

	/**
	 * A board that answered ({@code postings} set) or did not ({@code error} set). {@code indiaPostings} counts the
	 * listings in India or remote and open to India; SmartRecruiters and Workday boards are read only that far.
	 */
	public record Candidate(String provider, String boardId, Integer postings, Integer indiaPostings, String error) { }

	public record Discovery(String pageUrl, List<Candidate> candidates, String note) { }

	public Discovery discover(String careersUrl) {
		URI uri = address(careersUrl);
		WebPageFetcher.Page page;
		try {
			page = fetcher.fetch(uri);
		}
		catch (ProviderException exception) {
			log.info("Careers page discovery could not read the page ({})", exception.getMessage());
			return new Discovery(uri.toString(), List.of(), explain(exception.getMessage()));
		}
		List<Candidate> candidates = new ArrayList<>();
		List<AtsLinks.Board> boards = AtsLinks.find(page.uri() + "\n" + page.html());
		String renderNote = null;
		if (boards.isEmpty() && fetcher.canRender()) {
			// Many careers pages load their board with JavaScript; the requests it makes name the board.
			try {
				var rendered = fetcher.render(page.uri());
				boards = AtsLinks.find(rendered.page().html() + "\n" + String.join("\n", rendered.requestUrls()));
			}
			catch (ProviderException exception) {
				renderNote = "The page could not be rendered: " + explain(exception.getMessage());
			}
		}
		for (AtsLinks.Board board : boards.subList(0, Math.min(MAX_BOARDS, boards.size()))) {
			candidates.add(check(board.provider(), board.boardId()));
		}
		String pageUrl = page.uri().toString();
		// Reading every job page is slower, so it is tried only when no board was linked.
		if (candidates.isEmpty() && pageUrl.length() <= 180) candidates.add(check(JobSourceType.CAREERS_PAGE, pageUrl));
		String note = candidates.stream().anyMatch(candidate -> candidate.postings() != null) ? null
				: "No readable job board or structured job data was found."
						+ (fetcher.canRender() ? " Boards on systems other than Greenhouse, Lever, Ashby, SmartRecruiters,"
								+ " Workable, Recruitee, Personio, Workday, Keka, Zoho Recruit and Oracle are not supported."
								: " Pages that build their job list with JavaScript need the render worker (LUMIO_CRAWLER_URL).")
						+ (renderNote == null ? "" : " " + renderNote);
		return new Discovery(pageUrl, candidates, note);
	}

	private Candidate check(JobSourceType provider, String boardId) {
		try {
			var listings = adapters.get(provider).fetch(boardId, true).listings();
			long india = listings.stream().filter(listing -> IndiaLocations.openToIndia(listing.location(), listing.workMode())).count();
			return new Candidate(provider.name(), boardId, listings.size(), (int) india, null);
		}
		catch (RuntimeException exception) {
			String code = exception instanceof ProviderException ? exception.getMessage() : exception.getClass().getSimpleName();
			return new Candidate(provider.name(), boardId, null, null, explain(code));
		}
	}

	static String explain(String code) {
		return switch (code) {
			case "ROBOTS_DISALLOWED" -> "The site's robots.txt does not allow Lumio to read this page.";
			case "TOO_MANY_POSTINGS" -> "The board has more openings than Lumio reads one by one in a sync.";
			case "NOT_CONFIGURED" -> "This provider needs a key the operator hasn't set.";
			case "IllegalArgumentException" -> "The board identifier isn't in this provider's format.";
			case "NOINDEX" -> "The employer asks search sites not to list this page (noindex), so Lumio doesn't.";
			case "STAFFING_AGENCY" -> "A staffing agency's board, which does not say who the employer is.";
			case "UNSAFE_ADDRESS" -> "Only public http or https addresses can be read.";
			case "NOT_HTML" -> "The address is not a web page.";
			case "NO_STRUCTURED_JOBS" -> "The page has no schema.org job postings.";
			case "TOO_MANY_JOB_PAGES" -> "The page links to too many job pages to read one by one.";
			case "HTTP_404", "HTTP_410" -> "The page or board does not exist.";
			case "RENDERER_UNAVAILABLE" -> "The render worker did not answer.";
			case "RENDER_NAVIGATION_FAILED" -> "The browser could not open the page.";
			default -> "The page or board could not be read (" + code + ").";
		};
	}

	private static URI address(String value) {
		try {
			URI uri = URI.create(value == null ? "" : value.strip());
			if (uri.getHost() != null && List.of("http", "https").contains(String.valueOf(uri.getScheme()).toLowerCase(Locale.ROOT))) {
				return uri;
			}
		}
		catch (IllegalArgumentException exception) {
			// Reported below.
		}
		throw new ApiException(400, ErrorCodes.VALIDATION_FAILED, "Invalid request", "Enter the careers page address, starting with https://.");
	}
}
