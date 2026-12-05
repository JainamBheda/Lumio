package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/**
 * Remote OK public feed ({@code /api}): one array of recent listings, the first
 * element being a legal notice. It has no filters, so the board identifier is
 * {@code all}. Terms: link back to the Remote OK listing (followed) and name
 * Remote OK as the source; do not use its logo.
 */
@Component
public class RemoteOkAdapter implements JobSourceAdapter {

	private final ProviderClient client;
	private final String baseUrl;

	public RemoteOkAdapter(ProviderClient client, @Value("${lumio.jobs.remoteok-url:https://remoteok.com}") String baseUrl) {
		this.client = client;
		this.baseUrl = baseUrl;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.REMOTE_OK;
	}

	@Override
	public Fetched fetch(String boardId) {
		if (!"all".equalsIgnoreCase(boardId)) throw new IllegalArgumentException("Remote OK has one board: all.");
		var response = client.get(baseUrl + "/api");
		return new Fetched(map(response.body()), response.rateLimitResponses());
	}

	List<JobListing> map(JsonNode root) {
		List<JobListing> result = new ArrayList<>();
		for (JsonNode row : JobSourceAdapter.requireArray(root)) {
			// The legal notice and any other non-listing element has no id.
			if (text(row, "id").isEmpty()) continue;
			String url = text(row, "url");
			String apply = text(row, "apply_url");
			// Salary has no documented currency or period, so it is not stored.
			result.add(new JobListing(text(row, "id"), text(row, "position"), text(row, "location"), "REMOTE",
					JobSourceAdapter.employmentType(String.join(" ", JobSourceAdapter.strings(row.path("tags"), null))),
					text(row, "description"), apply.isEmpty() ? url : apply, url,
					JobSourceAdapter.timestamp(text(row, "date")), null, text(row, "company")));
		}
		return result;
	}
}
