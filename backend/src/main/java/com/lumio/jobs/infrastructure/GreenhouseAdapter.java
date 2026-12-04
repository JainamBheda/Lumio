package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/** Greenhouse Job Board API. The job list is not paginated. */
@Component
public class GreenhouseAdapter implements JobSourceAdapter {

	private final ProviderClient client;
	private final String baseUrl;

	public GreenhouseAdapter(ProviderClient client,
			@Value("${lumio.jobs.greenhouse-url:https://boards-api.greenhouse.io}") String baseUrl) {
		this.client = client;
		this.baseUrl = baseUrl;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.GREENHOUSE;
	}

	@Override
	public Fetched fetch(String boardId) {
		var response = client.get(baseUrl + "/v1/boards/" + JobSourceAdapter.segment(boardId) + "/jobs?content=true");
		return new Fetched(map(response.body()), response.rateLimitResponses());
	}

	List<JobListing> map(JsonNode root) {
		List<JobListing> result = new ArrayList<>();
		for (JsonNode row : JobSourceAdapter.requireArray(root.path("jobs"))) {
			String location = text(row.path("location"), "name");
			if (location.isEmpty()) {
				location = JobSourceAdapter.locations(JobSourceAdapter.strings(row.path("offices"), "name"));
			}
			String url = text(row, "absolute_url");
			// Content arrives with its markup escaped; it is cleaned during ingestion.
			result.add(new JobListing(text(row, "id"), text(row, "title"), location,
					JobSourceAdapter.workMode(location), employmentType(row.path("metadata")), text(row, "content"),
					url, url, JobSourceAdapter.timestamp(text(row, "first_published")), null));
		}
		return result;
	}

	/** Employment type is an optional custom field, so it is used only when a board names it. */
	private static String employmentType(JsonNode metadata) {
		for (JsonNode field : metadata) {
			String name = text(field, "name").toLowerCase(Locale.ROOT);
			if (name.contains("employment type") || name.contains("time type")) {
				return JobSourceAdapter.employmentType(text(field, "value"));
			}
		}
		return "UNKNOWN";
	}
}
