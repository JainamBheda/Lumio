package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Jooble's REST API ({@code POST /api/{key}}), which needs the operator's key ({@code LUMIO_JOOBLE_API_KEY}); keys are
 * issued per country site. Without one nothing is fetched. The board identifier is a search: {@code all},
 * {@code keywords} or {@code keywords@place}, in India unless a place is given. The free plan allows 100 requests a
 * day, so a sync reads at most {@link #MAX_PAGES} pages; schedule Jooble sources a few hours apart. Jooble returns a
 * snippet of each description and a link to its own page, which is where candidates go.
 */
@Component
public class JoobleAdapter implements JobSourceAdapter {

	static final int PAGE_SIZE = 50;
	static final int MAX_PAGES = 3;

	private final ProviderClient client;
	private final ObjectMapper mapper;
	private final String baseUrl;
	private final String apiKey;

	public JoobleAdapter(ProviderClient client, ObjectMapper mapper,
			@Value("${lumio.jobs.jooble.url:https://jooble.org}") String baseUrl,
			@Value("${lumio.jobs.jooble.api-key:}") String apiKey) {
		this.client = client;
		this.mapper = mapper;
		this.baseUrl = baseUrl;
		this.apiKey = apiKey == null ? "" : apiKey.strip();
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.JOOBLE;
	}

	public boolean configured() {
		return apiKey.matches("[A-Za-z0-9-]{8,80}");
	}

	@Override
	public Fetched fetch(String boardId) {
		AdzunaAdapter.Search search = AdzunaAdapter.Search.parse(boardId);
		if (!configured()) throw new ProviderException("NOT_CONFIGURED", 0);
		List<JobListing> result = new ArrayList<>();
		int rateLimited = 0;
		for (int page = 1; page <= MAX_PAGES; page++) {
			Map<String, Object> query = new LinkedHashMap<>();
			query.put("keywords", search.keywords());
			query.put("location", search.place().isEmpty() ? "India" : search.place());
			query.put("page", page);
			query.put("ResultOnPage", PAGE_SIZE);
			var response = client.post(baseUrl + "/api/" + apiKey, mapper.writeValueAsString(query));
			rateLimited += response.rateLimitResponses();
			List<JobListing> listings = map(response.body());
			result.addAll(listings);
			long total = response.body().path("totalCount").asLong(0);
			if (listings.size() < PAGE_SIZE || (long) page * PAGE_SIZE >= total) break;
		}
		return new Fetched(result, rateLimited);
	}

	List<JobListing> map(JsonNode root) {
		List<JobListing> result = new ArrayList<>();
		for (JsonNode row : JobSourceAdapter.requireArray(root.path("jobs"))) {
			String url = text(row, "link");
			String salary = text(row, "salary");
			result.add(new JobListing(text(row, "id"), AdzunaAdapter.plain(text(row, "title")), text(row, "location"),
					JobSourceAdapter.workMode(text(row, "type")), JobSourceAdapter.employmentType(text(row, "type")),
					text(row, "snippet"), url, url, JobSourceAdapter.date(text(row, "updated")),
					salary.isEmpty() ? null : salary, text(row, "company")));
		}
		return result;
	}
}
