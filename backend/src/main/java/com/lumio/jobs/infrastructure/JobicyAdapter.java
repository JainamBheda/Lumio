package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/**
 * Jobicy remote jobs feed ({@code /api/jobs}). The board identifier is a region
 * slug from {@code ?get=locations} such as {@code india} or {@code anywhere}, or
 * {@code all}. Pages are followed by cursor; the feed covers the last seven days.
 * Terms: free use including commercial, credit Jobicy and link to its listing,
 * at most one automated pass an hour.
 */
@Component
public class JobicyAdapter implements JobSourceAdapter {

	/** 100 listings a page; a longer feed is treated as unreadable rather than partly read. */
	static final int MAX_PAGES = 20;

	private final ProviderClient client;
	private final String baseUrl;
	private final Clock clock;

	public JobicyAdapter(ProviderClient client, @Value("${lumio.jobs.jobicy-url:https://jobicy.com}") String baseUrl,
			Clock clock) {
		this.client = client;
		this.baseUrl = baseUrl;
		this.clock = clock;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.JOBICY;
	}

	@Override
	public Fetched fetch(String boardId) {
		String region = "all".equalsIgnoreCase(boardId) ? "" : "&geo=" + JobSourceAdapter.segment(boardId);
		List<JobListing> result = new ArrayList<>();
		int rateLimited = 0;
		String cursor = null;
		for (int page = 0; page < MAX_PAGES; page++) {
			String url = baseUrl + "/api/jobs?count=100" + region
					+ (cursor == null ? "" : "&cursor=" + JobSourceAdapter.segment(cursor));
			var response = client.get(url);
			rateLimited += response.rateLimitResponses();
			JsonNode body = response.body();
			if (body.path("success").isBoolean() && !body.path("success").asBoolean()) {
				throw new ProviderException("Invalid provider response", rateLimited);
			}
			result.addAll(map(body));
			cursor = text(body, "nextCursor");
			if (!body.path("hasMore").asBoolean(false) || cursor.isEmpty()) return new Fetched(result, rateLimited);
		}
		// Closing listings from a partial read would close open roles.
		throw new ProviderException("Invalid provider response: too many pages", rateLimited);
	}

	List<JobListing> map(JsonNode root) {
		Instant now = clock.instant();
		List<JobListing> result = new ArrayList<>();
		for (JsonNode row : JobSourceAdapter.requireArray(root.path("jobs"))) {
			// Jobicy asks for closed roles to be shown as unavailable; an expired one is left out.
			Instant expires = JobSourceAdapter.timestamp(text(row, "expiryDate"));
			if (expires != null && !expires.isAfter(now)) continue;
			String url = text(row, "url");
			result.add(new JobListing(text(row, "id"), text(row, "jobTitle"), text(row, "jobGeo"), "REMOTE",
					JobSourceAdapter.employmentType(String.join(" ", JobSourceAdapter.strings(row.path("jobType"), null))),
					text(row, "jobDescription"), url, url, JobSourceAdapter.timestamp(text(row, "pubDate")),
					salary(row), text(row, "companyName")));
		}
		return result;
	}

	/** Only the range, currency and period Jobicy sent; nothing is converted or guessed. */
	static String salary(JsonNode row) {
		long min = row.path("salaryMin").asLong(0);
		long max = row.path("salaryMax").asLong(0);
		String currency = text(row, "salaryCurrency");
		if (min <= 0 && max <= 0 || currency.isEmpty()) return null;
		NumberFormat number = NumberFormat.getIntegerInstance(Locale.ENGLISH);
		String amount = min > 0 && max > 0 && min != max ? number.format(min) + "–" + number.format(max)
				: number.format(Math.max(min, max));
		String period = switch (text(row, "salaryPeriod").toLowerCase(Locale.ROOT)) {
			case "yearly" -> " a year";
			case "monthly" -> " a month";
			case "weekly" -> " a week";
			case "hourly" -> " an hour";
			default -> "";
		};
		return currency + " " + amount + period;
	}
}
