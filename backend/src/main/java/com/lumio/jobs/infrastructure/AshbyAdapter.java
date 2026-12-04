package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/** Ashby public job posting API. The response is not paginated. */
@Component
public class AshbyAdapter implements JobSourceAdapter {

	private final ProviderClient client;
	private final String baseUrl;

	public AshbyAdapter(ProviderClient client,
			@Value("${lumio.jobs.ashby-url:https://api.ashbyhq.com}") String baseUrl) {
		this.client = client;
		this.baseUrl = baseUrl;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.ASHBY;
	}

	@Override
	public Fetched fetch(String boardId) {
		var response = client.get(baseUrl + "/posting-api/job-board/" + JobSourceAdapter.segment(boardId)
				+ "?includeCompensation=true");
		return new Fetched(map(response.body()), response.rateLimitResponses());
	}

	List<JobListing> map(JsonNode root) {
		List<JobListing> result = new ArrayList<>();
		for (JsonNode row : JobSourceAdapter.requireArray(root.path("jobs"))) {
			// Unlisted postings are meant to be reached only by direct link.
			if (row.path("isListed").isBoolean() && !row.path("isListed").asBoolean()) continue;
			List<String> places = new ArrayList<>();
			places.add(text(row, "location"));
			places.addAll(JobSourceAdapter.strings(row.path("secondaryLocations"), "location"));
			String url = text(row, "jobUrl");
			String apply = text(row, "applyUrl");
			String description = text(row, "descriptionHtml");
			result.add(new JobListing(text(row, "id"), text(row, "title"), JobSourceAdapter.locations(places),
					JobSourceAdapter.workMode(text(row, "workplaceType")),
					JobSourceAdapter.employmentType(text(row, "employmentType").replaceAll("(?<=[a-z])(?=[A-Z])", " ")),
					description.isEmpty() ? text(row, "descriptionPlain") : description,
					apply.isEmpty() ? url : apply, url, JobSourceAdapter.timestamp(text(row, "publishedAt")),
					compensation(row)));
		}
		return result;
	}

	/** Shown only when the employer chose to display it. */
	private static String compensation(JsonNode row) {
		if (!row.path("shouldDisplayCompensationOnJobPostings").asBoolean(false)) return null;
		String summary = text(row.path("compensation"), "compensationTierSummary");
		return summary.isEmpty() ? null : summary;
	}
}
