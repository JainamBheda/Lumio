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

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/**
 * An Oracle Recruiting careers site, read through the Oracle REST resources its own pages load without signing in: the
 * list in pages, then one request per opening for its description. robots.txt is checked before each read. The board
 * identifier is {@code {host}/{site}}, as in {@code acme.fa.us2.oraclecloud.com/CX_1}.
 */
@Component
public class OracleRecruitingAdapter implements JobSourceAdapter {

	static final int PAGE_SIZE = 200;
	static final int MAX_PAGES = 50;
	/** Openings read one by one in a sync, at most; a larger board fails rather than being partly read. */
	static final int MAX_DETAILS = 400;
	private static final Pattern BOARD = Pattern.compile(
			"([a-z0-9-]+\\.fa(?:\\.[a-z0-9]+)?\\.oraclecloud\\.com)/([A-Za-z0-9_-]{1,60})");

	private final ProviderClient client;
	private final WebPageFetcher robots;
	private final String originOverride;

	/** {@code originOverride} replaces {@code https://{host}} (tests only); empty uses the board's own host. */
	public OracleRecruitingAdapter(ProviderClient client, WebPageFetcher robots,
			@Value("${lumio.jobs.oracle-origin:}") String originOverride) {
		this.client = client;
		this.robots = robots;
		this.originOverride = originOverride == null ? "" : originOverride.strip();
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.ORACLE;
	}

	@Override
	public Fetched fetch(String boardId) {
		return fetch(boardId, false);
	}

	@Override
	public Fetched fetch(String boardId, boolean indiaOnly) {
		Matcher board = BOARD.matcher(boardId == null ? "" : boardId.strip());
		if (!board.matches()) throw new IllegalArgumentException("An Oracle board is {host}.oraclecloud.com/{site}.");
		String site = board.group(2);
		String origin = originOverride.isEmpty() ? "https://" + board.group(1) : originOverride;
		String api = origin + "/hcmRestApi/resources/latest/";
		String pages = "https://" + board.group(1) + "/hcmUI/CandidateExperience/en/sites/" + site + "/job/";
		if (!robots.allowed(URI.create(api + "recruitingCEJobRequisitions"))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
		List<JsonNode> wanted = new ArrayList<>();
		int rateLimited = 0;
		for (int page = 0; ; page++) {
			if (page == MAX_PAGES) throw new ProviderException("TOO_MANY_POSTINGS", rateLimited);
			var response = client.get(api + "recruitingCEJobRequisitions?onlyData=true&expand=requisitionList.secondaryLocations"
					+ "&finder=findReqs;siteNumber=" + site + ",limit=" + PAGE_SIZE + ",offset=" + page * PAGE_SIZE
					+ ",sortBy=POSTING_DATES_DESC");
			rateLimited += response.rateLimitResponses();
			JsonNode result = response.body().path("items").path(0);
			JsonNode jobs = JobSourceAdapter.requireArray(result.path("requisitionList"));
			for (JsonNode job : jobs) {
				if (text(job, "Id").matches("[A-Za-z0-9_-]{1,60}") && (!indiaOnly || inIndia(job))) wanted.add(job);
			}
			if (jobs.isEmpty() || (page + 1) * PAGE_SIZE >= result.path("TotalJobsCount").asInt(0)) break;
		}
		if (wanted.size() > MAX_DETAILS) throw new ProviderException("TOO_MANY_POSTINGS", rateLimited);
		List<JobListing> listings = new ArrayList<>();
		for (JsonNode job : wanted) {
			String id = text(job, "Id");
			var response = client.get(api + "recruitingCEJobRequisitionDetails?expand=all&onlyData=true&finder=ById;Id=%22" + id
					+ "%22,siteNumber=" + site);
			rateLimited += response.rateLimitResponses();
			JsonNode detail = response.body().path("items").path(0);
			// An opening taken down since the list was read has no detail.
			if (detail.isObject()) listings.add(map(job, detail, pages + id));
		}
		return new Fetched(listings, rateLimited);
	}

	private static boolean inIndia(JsonNode job) {
		if (text(job, "PrimaryLocationCountry").equalsIgnoreCase("IN")) return true;
		for (JsonNode place : job.path("secondaryLocations")) {
			if (text(place, "CountryCode").equalsIgnoreCase("IN")) return true;
		}
		return false;
	}

	private static JobListing map(JsonNode job, JsonNode detail, String page) {
		List<String> places = new ArrayList<>();
		places.add(text(job, "PrimaryLocation"));
		for (JsonNode place : job.path("secondaryLocations")) places.add(text(place, "Name"));
		String location = JobSourceAdapter.locations(places);
		// Oracle's country code says so even where an employer's place name doesn't.
		if (inIndia(job) && !location.toLowerCase(Locale.ROOT).contains("india")) {
			location = JobSourceAdapter.place(location, "India");
		}
		StringBuilder description = new StringBuilder();
		for (String part : List.of("ExternalDescriptionStr", "ExternalResponsibilitiesStr", "ExternalQualificationsStr")) {
			if (!text(detail, part).isEmpty()) description.append(text(detail, part)).append('\n');
		}
		String type = JobSourceAdapter.employmentType(text(detail, "JobSchedule"));
		if ("INTERNSHIP".equals(JobSourceAdapter.employmentType(text(job, "Title")))) type = "INTERNSHIP";
		String posted = text(detail, "ExternalPostedStartDate");
		return new JobListing(text(job, "Id"), text(job, "Title"), location, JobSourceAdapter.workMode(text(job, "WorkplaceType")),
				type, description.toString().strip(), page, page,
				JobSourceAdapter.date(posted.isEmpty() ? text(job, "PostedDate") : posted), null, null,
				JobSourceAdapter.date(text(detail, "ExternalPostedEndDate")));
	}
}
