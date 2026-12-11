package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.IndiaLocations;
import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/**
 * A Workday career site ({@code {tenant}.wd{n}.myworkdayjobs.com/{site}}), read through the JSON its own pages load
 * ({@code /wday/cxs/{tenant}/{site}/jobs} and one request per job). This is not a published API: the founder approved
 * using it on 2026-12-08, it can change without notice, and Workday's terms for its own sites forbid scraping (see
 * docs/job-sources.md). robots.txt is checked for the career site before each read. The board identifier is
 * {@code {host}/{site}}, as in {@code acme.wd3.myworkdayjobs.com/External}.
 */
@Component
public class WorkdayAdapter implements JobSourceAdapter {

	/** Workday refuses pages larger than 20. */
	static final int PAGE_SIZE = 20;
	static final int MAX_PAGES = 150;
	/** Jobs read one by one in a sync, at most; a larger board fails rather than being partly read. */
	static final int MAX_DETAILS = 300;
	private static final Pattern BOARD = Pattern.compile("([a-z0-9-]+)\\.(wd\\d{1,3})\\.myworkdayjobs\\.com/([A-Za-z0-9_-]{1,100})");
	private static final Pattern SEVERAL = Pattern.compile("(?i)^\\d+\\s+locations?$");

	private final ProviderClient client;
	private final WebPageFetcher robots;
	private final String originOverride;

	/** {@code originOverride} replaces {@code https://{host}} (tests only); empty uses the board's own host. */
	public WorkdayAdapter(ProviderClient client, WebPageFetcher robots,
			@Value("${lumio.jobs.workday-origin:}") String originOverride) {
		this.client = client;
		this.robots = robots;
		this.originOverride = originOverride == null ? "" : originOverride.strip();
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.WORKDAY;
	}

	/** The tenant, host and site of a board identifier. */
	record Board(String host, String tenant, String site) { }

	/** The host is matched in lower case; the site keeps its case, which Workday's paths need. */
	static Board board(String boardId) {
		String value = boardId == null ? "" : boardId.strip();
		int slash = value.indexOf('/');
		Matcher matcher = BOARD.matcher(slash < 0 ? value : value.substring(0, slash).toLowerCase(Locale.ROOT) + value.substring(slash));
		if (!matcher.matches()) {
			throw new IllegalArgumentException("A Workday board is {tenant}.wd{n}.myworkdayjobs.com/{site}.");
		}
		return new Board(matcher.group(1) + "." + matcher.group(2) + ".myworkdayjobs.com", matcher.group(1), matcher.group(3));
	}

	@Override
	public Fetched fetch(String boardId) {
		return fetch(boardId, false);
	}

	@Override
	public Fetched fetch(String boardId, boolean indiaOnly) {
		Board board = board(boardId);
		String origin = originOverride.isEmpty() ? "https://" + board.host() : originOverride;
		String api = origin + "/wday/cxs/" + board.tenant() + "/" + board.site();
		if (!robots.allowed(URI.create(origin + "/" + board.site() + "/")) || !robots.allowed(URI.create(api + "/jobs"))) {
			throw new ProviderException("ROBOTS_DISALLOWED", 0);
		}
		List<JsonNode> wanted = new ArrayList<>();
		int rateLimited = 0;
		int total = -1;
		for (int page = 0; ; page++) {
			if (page == MAX_PAGES) throw new ProviderException("TOO_MANY_POSTINGS", rateLimited);
			var response = client.post(api + "/jobs",
					"{\"appliedFacets\":{},\"limit\":" + PAGE_SIZE + ",\"offset\":" + page * PAGE_SIZE + ",\"searchText\":\"\"}");
			rateLimited += response.rateLimitResponses();
			JsonNode postings = JobSourceAdapter.requireArray(response.body().path("jobPostings"));
			// Workday sends the total on the first page only.
			if (total < 0) total = response.body().path("total").asInt(0);
			for (JsonNode posting : postings) {
				if (text(posting, "externalPath").isEmpty()) continue;
				if (!indiaOnly || mayBeInIndia(text(posting, "locationsText"))) wanted.add(posting);
			}
			if (postings.isEmpty() || (page + 1) * PAGE_SIZE >= total) break;
		}
		if (wanted.size() > MAX_DETAILS) throw new ProviderException("TOO_MANY_POSTINGS", rateLimited);
		List<JobListing> listings = new ArrayList<>();
		for (JsonNode posting : wanted) {
			String path = text(posting, "externalPath");
			if (!path.startsWith("/job/")) continue;
			var detail = client.get(api + path);
			rateLimited += detail.rateLimitResponses();
			JobListing listing = map(detail.body().path("jobPostingInfo"), "https://" + board.host() + "/" + board.site() + path);
			if (listing != null) listings.add(listing);
		}
		return new Fetched(listings, rateLimited);
	}

	/** A listing in India, one in several places (only its page says which) or one without a stated place. */
	static boolean mayBeInIndia(String locationsText) {
		return locationsText.isBlank() || IndiaLocations.matches(locationsText) || SEVERAL.matcher(locationsText.strip()).matches()
				|| locationsText.toLowerCase(Locale.ROOT).contains("remote");
	}

	JobListing map(JsonNode info, String pageUrl) {
		if (!info.isObject()) return null;
		List<String> places = new ArrayList<>();
		places.add(text(info, "location"));
		for (JsonNode extra : info.path("additionalLocations")) places.add(extra.asString(""));
		String country = text(info.path("country"), "descriptor");
		String location = JobSourceAdapter.locations(places);
		if (!country.isEmpty() && !location.toLowerCase(Locale.ROOT).contains(country.toLowerCase(Locale.ROOT))) {
			location = location.isEmpty() ? country : location + "; " + country;
		}
		String url = text(info, "externalUrl");
		if (!url.startsWith("https://")) url = pageUrl;
		String id = text(info, "jobReqId");
		return new JobListing(id.isEmpty() ? text(info, "id") : id, text(info, "title"), location,
				JobSourceAdapter.workMode(text(info, "remoteType")), JobSourceAdapter.employmentType(text(info, "timeType")),
				text(info, "jobDescription"), url, url, JobSourceAdapter.date(text(info, "startDate")), null);
	}
}
