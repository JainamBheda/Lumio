package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/** Lever Postings API, read in pages with {@code skip} and {@code limit}. */
@Component
public class LeverAdapter implements JobSourceAdapter {

	private static final int MAX_PAGES = 50;

	private final ProviderClient client;
	private final String baseUrl;
	private final int pageSize;

	public LeverAdapter(ProviderClient client,
			@Value("${lumio.jobs.lever-url:https://api.lever.co}") String baseUrl,
			@Value("${lumio.jobs.lever-page-size:100}") int pageSize) {
		this.client = client;
		this.baseUrl = baseUrl;
		this.pageSize = Math.max(1, pageSize);
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.LEVER;
	}

	@Override
	public Fetched fetch(String boardId) {
		List<JobListing> listings = new ArrayList<>();
		int rateLimited = 0;
		for (int page = 0; page < MAX_PAGES; page++) {
			var response = client.get(baseUrl + "/v0/postings/" + JobSourceAdapter.segment(boardId)
					+ "?mode=json&skip=" + page * pageSize + "&limit=" + pageSize);
			rateLimited += response.rateLimitResponses();
			List<JobListing> batch = map(response.body());
			listings.addAll(batch);
			if (batch.size() < pageSize) return new Fetched(listings, rateLimited);
		}
		// A partial list must not be treated as the whole board, or the rest would be closed.
		throw new ProviderException("Invalid provider response: too many pages", rateLimited);
	}

	List<JobListing> map(JsonNode root) {
		List<JobListing> result = new ArrayList<>();
		for (JsonNode row : JobSourceAdapter.requireArray(root)) {
			JsonNode categories = row.path("categories");
			List<String> places = new ArrayList<>();
			places.add(text(categories, "location"));
			places.addAll(JobSourceAdapter.strings(categories.path("allLocations"), null));
			String hosted = text(row, "hostedUrl");
			String apply = text(row, "applyUrl");
			JsonNode created = row.path("createdAt");
			result.add(new JobListing(text(row, "id"), text(row, "text"), JobSourceAdapter.locations(places),
					JobSourceAdapter.workMode(text(row, "workplaceType")),
					JobSourceAdapter.employmentType(text(categories, "commitment")), description(row),
					apply.isEmpty() ? hosted : apply, hosted,
					created.isNumber() ? Instant.ofEpochMilli(created.asLong()) : null, null));
		}
		return result;
	}

	/** Requirements usually live in {@code lists}, outside the main description. */
	private static String description(JsonNode row) {
		StringBuilder html = new StringBuilder();
		String body = text(row, "description");
		html.append(body.isEmpty() ? text(row, "descriptionPlain") : body);
		for (JsonNode list : row.path("lists")) {
			html.append("<p>").append(text(list, "text")).append("</p><ul>").append(text(list, "content")).append("</ul>");
		}
		String closing = text(row, "additional");
		html.append("<p></p>").append(closing.isEmpty() ? text(row, "additionalPlain") : closing);
		return html.toString();
	}
}
