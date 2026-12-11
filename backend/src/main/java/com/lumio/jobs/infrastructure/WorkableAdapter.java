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
 * A Workable careers page, through the public jobs widget endpoint
 * ({@code apply.workable.com/api/v1/widget/accounts/{account}?details=true}) that careers pages embed. The board
 * identifier is the account name in {@code apply.workable.com/{account}}. One request returns every published job with
 * its description. robots.txt is checked before each read.
 */
@Component
public class WorkableAdapter implements JobSourceAdapter {

	private final ProviderClient client;
	private final WebPageFetcher robots;
	private final String baseUrl;

	public WorkableAdapter(ProviderClient client, WebPageFetcher robots,
			@Value("${lumio.jobs.workable-url:https://apply.workable.com}") String baseUrl) {
		this.client = client;
		this.robots = robots;
		this.baseUrl = baseUrl;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.WORKABLE;
	}

	@Override
	public Fetched fetch(String boardId) {
		String account = JobSourceAdapter.requireSlug(boardId, 100);
		String url = baseUrl + "/api/v1/widget/accounts/" + JobSourceAdapter.segment(account) + "?details=true";
		if (!robots.allowed(URI.create(url))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
		var response = client.get(url);
		JsonNode body = response.body();
		if (!body.isObject()) throw new ProviderException("Invalid provider response", response.rateLimitResponses());
		String name = text(body, "name");
		return new Fetched(map(body), response.rateLimitResponses(), name.isEmpty() ? null : name);
	}

	List<JobListing> map(JsonNode root) {
		List<JobListing> result = new ArrayList<>();
		for (JsonNode job : JobSourceAdapter.requireArray(root.path("jobs"))) {
			List<String> places = new ArrayList<>();
			for (JsonNode location : job.path("locations")) {
				if (location.path("hidden").asBoolean(false)) continue;
				places.add(JobSourceAdapter.place(text(location, "city"), text(location, "region"), text(location, "country")));
			}
			if (places.isEmpty()) places.add(JobSourceAdapter.place(text(job, "city"), text(job, "state"), text(job, "country")));
			String page = text(job, "url");
			String apply = text(job, "application_url");
			result.add(new JobListing(text(job, "shortcode"), text(job, "title"), JobSourceAdapter.locations(places),
					workMode(job), JobSourceAdapter.employmentType(text(job, "employment_type")), description(job),
					apply.isEmpty() ? page : apply, page.isEmpty() ? apply : page,
					JobSourceAdapter.date(firstNonBlank(text(job, "published_on"), text(job, "created_at"))), null));
		}
		return result;
	}

	/** {@code workplace_type} when the account sends it, otherwise only the remote flag is known. */
	private static String workMode(JsonNode job) {
		String workplace = text(job, "workplace_type").toLowerCase(Locale.ROOT);
		if (!workplace.isEmpty()) return JobSourceAdapter.workMode(workplace.replace("on_site", "onsite"));
		return job.path("telecommuting").asBoolean(false) ? "REMOTE" : "UNKNOWN";
	}

	private static String description(JsonNode job) {
		List<String> parts = new ArrayList<>();
		for (String field : List.of("description", "requirements", "benefits")) {
			String value = text(job, field);
			if (!value.isEmpty()) parts.add(value);
		}
		return String.join("\n", parts);
	}

	private static String firstNonBlank(String first, String second) {
		return first.isEmpty() ? second : first;
	}
}
