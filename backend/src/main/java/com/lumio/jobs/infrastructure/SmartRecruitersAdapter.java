package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/**
 * A SmartRecruiters company, through the public Posting API ({@code /v1/companies/{company}/postings}, no key). The
 * board identifier is the company identifier at the end of its careers address. The list carries no descriptions, so
 * each posting is read once more; for sources limited to India only postings located in India are read that way.
 *
 * <p>robots.txt on {@code api.smartrecruiters.com} is checked before each read. On 2026-12-08 it allowed only
 * LinkedIn's crawler, so this adapter reads nothing until that changes (see docs/job-sources.md).
 */
@Component
public class SmartRecruitersAdapter implements JobSourceAdapter {

	static final int PAGE_SIZE = 100;
	static final int MAX_PAGES = 20;
	/** Postings read one by one in a sync, at most; a larger board fails rather than being partly read. */
	static final int MAX_DETAILS = 300;

	private final ProviderClient client;
	private final WebPageFetcher robots;
	private final String baseUrl;

	public SmartRecruitersAdapter(ProviderClient client, WebPageFetcher robots,
			@Value("${lumio.jobs.smartrecruiters-url:https://api.smartrecruiters.com}") String baseUrl) {
		this.client = client;
		this.robots = robots;
		this.baseUrl = baseUrl;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.SMARTRECRUITERS;
	}

	@Override
	public Fetched fetch(String boardId) {
		return fetch(boardId, false);
	}

	@Override
	public Fetched fetch(String boardId, boolean indiaOnly) {
		String company = JobSourceAdapter.requireSlug(boardId, 100);
		String postings = baseUrl + "/v1/companies/" + JobSourceAdapter.segment(company) + "/postings";
		if (!robots.allowed(URI.create(postings))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
		List<JsonNode> items = new ArrayList<>();
		int rateLimited = 0;
		String employer = null;
		for (int page = 0; ; page++) {
			if (page == MAX_PAGES) throw new ProviderException("Invalid provider response: too many pages", rateLimited);
			var response = client.get(postings + "?limit=" + PAGE_SIZE + "&offset=" + page * PAGE_SIZE);
			rateLimited += response.rateLimitResponses();
			JsonNode content = JobSourceAdapter.requireArray(response.body().path("content"));
			for (JsonNode item : content) {
				if (employer == null && !text(item.path("company"), "name").isEmpty()) employer = text(item.path("company"), "name");
				if (!indiaOnly || "in".equalsIgnoreCase(text(item.path("location"), "country"))) items.add(item);
			}
			int total = response.body().path("totalFound").asInt(0);
			if (content.isEmpty() || (page + 1) * PAGE_SIZE >= total) break;
		}
		if (items.size() > MAX_DETAILS) throw new ProviderException("TOO_MANY_POSTINGS", rateLimited);
		List<JobListing> listings = new ArrayList<>();
		for (JsonNode item : items) {
			String id = text(item, "id");
			if (id.isEmpty()) continue;
			var detail = client.get(postings + "/" + JobSourceAdapter.segment(id));
			rateLimited += detail.rateLimitResponses();
			listings.add(map(item, detail.body()));
		}
		return new Fetched(listings, rateLimited, employer);
	}

	JobListing map(JsonNode item, JsonNode detail) {
		JsonNode location = detail.path("location").isObject() ? detail.path("location") : item.path("location");
		String country = text(location, "country");
		String place = JobSourceAdapter.place(text(location, "city"), text(location, "region"),
				"in".equalsIgnoreCase(country) ? "India" : country.toUpperCase(Locale.ROOT));
		String apply = text(detail, "applyUrl");
		String page = text(detail, "postingUrl");
		JsonNode employment = detail.path("typeOfEmployment").isObject() ? detail.path("typeOfEmployment") : item.path("typeOfEmployment");
		return new JobListing(text(item, "id"), text(item, "name"), place, workMode(location),
				JobSourceAdapter.employmentType(text(employment, "label")), description(detail.path("jobAd").path("sections")),
				apply.isEmpty() ? page : apply, page.isEmpty() ? apply : page,
				JobSourceAdapter.date(text(item, "releasedDate")), null);
	}

	private static String workMode(JsonNode location) {
		if (location.path("remote").asBoolean(false)) return "REMOTE";
		if (location.path("hybrid").asBoolean(false)) return "HYBRID";
		return location.has("remote") ? "ONSITE" : "UNKNOWN";
	}

	private static String description(JsonNode sections) {
		StringBuilder text = new StringBuilder();
		for (String name : List.of("jobDescription", "qualifications", "additionalInformation", "companyDescription")) {
			JsonNode section = sections.path(name);
			String body = text(section, "text");
			if (body.isEmpty()) continue;
			String title = text(section, "title");
			if (!title.isEmpty()) text.append("<h3>").append(title.replace("<", "&lt;")).append("</h3>\n");
			text.append(body).append('\n');
		}
		return text.toString().strip();
	}
}
