package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobNormalizationService;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/**
 * A Keka careers portal ({@code {company}.keka.com/careers}), used by many Indian employers. The page names the feed its
 * own job list loads, and that feed returns every opening with its description, so a sync is two requests. It isn't a
 * documented API and can change; robots.txt, which allows {@code /careers}, is checked before each read, and a portal its
 * employer keeps out of search sites ({@code noindex}) is not read. The board identifier is the company's subdomain.
 */
@Component
public class KekaAdapter implements JobSourceAdapter {

	private static final Pattern FEED = Pattern.compile(
			"/ats/documents/([0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})/");
	/** The default page title; an employer that wrote its own title is not guessed at. */
	private static final Pattern NAMED = Pattern.compile("(?i)<title>\\s*Careers at ([^<|]{2,120}?)\\s*</title>");

	private final ProviderClient client;
	private final WebPageFetcher pages;
	private final String siteTemplate;

	/** {@code siteTemplate} has one {@code %s} for the subdomain. */
	public KekaAdapter(ProviderClient client, WebPageFetcher pages,
			@Value("${lumio.jobs.keka-url:https://%s.keka.com}") String siteTemplate) {
		this.client = client;
		this.pages = pages;
		this.siteTemplate = siteTemplate;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.KEKA;
	}

	@Override
	public Fetched fetch(String boardId) {
		String company = JobSourceAdapter.requireSlug(boardId, 63);
		if (company.contains(".") || company.contains("_")) throw new IllegalArgumentException("A Keka board is a subdomain.");
		String site = siteTemplate.formatted(company) + "/careers";
		WebPageFetcher.Page page = pages.fetch(URI.create(site));
		// Keka answers an unknown company with an ordinary page.
		if (page.uri().getPath().endsWith("/TenantNotFound.html")) throw new ProviderException("HTTP_404", 0);
		if (JobSourceAdapter.noindex(page.html())) throw new ProviderException("NOINDEX", 0);
		Matcher feed = FEED.matcher(page.html());
		if (!feed.find()) throw new ProviderException("Invalid provider response", 0);
		String url = site + "/api/embedjobs/default/active/" + feed.group(1);
		if (!pages.allowed(URI.create(url))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
		var response = client.get(url);
		Matcher named = NAMED.matcher(page.html());
		return new Fetched(map(response.body(), site), response.rateLimitResponses(),
				named.find() ? new JobNormalizationService().readableDescription(named.group(1)) : null);
	}

	List<JobListing> map(JsonNode root, String site) {
		List<JobListing> result = new ArrayList<>();
		for (JsonNode job : JobSourceAdapter.requireArray(root)) {
			String id = text(job, "id");
			if (!id.matches("\\d{1,20}")) continue;
			String title = text(job, "title");
			List<String> places = new ArrayList<>();
			for (JsonNode place : job.path("jobLocations")) {
				String city = text(place, "city");
				places.add(JobSourceAdapter.place(city.isEmpty() ? text(place, "name") : city, text(place, "countryName")));
			}
			String location = JobSourceAdapter.locations(places);
			String page = site + "/jobdetails/" + id;
			result.add(new JobListing(id, title, location, JobSourceAdapter.workMode(location), employmentType(job, title),
					JobSourceAdapter.experienceLine(text(job, "experience")) + text(job, "description"), page, page,
					JobSourceAdapter.date(text(job, "publishedOn")), pay(job.path("salaryRange"))));
		}
		return result;
	}

	/** Keka's own page shows 2 as full time. Its other codes aren't documented, so they stay unknown. */
	private static String employmentType(JsonNode job, String title) {
		if ("INTERNSHIP".equals(JobSourceAdapter.employmentType(title))) return "INTERNSHIP";
		return job.path("jobType").asInt(0) == 2 ? "FULL_TIME" : "UNKNOWN";
	}

	private static String pay(JsonNode salary) {
		if (!salary.isObject()) return null;
		String period = switch (salary.path("salaryPeriod").asInt(0)) {
			case 1 -> "hour";
			case 3 -> "month";
			case 4 -> "year";
			default -> null;
		};
		return JobSourceAdapter.pay(text(salary, "currency"), Math.round(salary.path("minimum").asDouble(0)),
				Math.round(salary.path("maximum").asDouble(0)), period);
	}
}
