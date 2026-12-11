package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/**
 * A Recruitee careers site, through its documented public Careers Site API ({@code {company}.recruitee.com/api/offers/},
 * no key). The board identifier is the company's subdomain. One request returns every published offer with its
 * description. robots.txt is checked before each read.
 */
@Component
public class RecruiteeAdapter implements JobSourceAdapter {

	private final ProviderClient client;
	private final WebPageFetcher robots;
	private final String siteTemplate;

	/** {@code siteTemplate} has one {@code %s} for the subdomain. */
	public RecruiteeAdapter(ProviderClient client, WebPageFetcher robots,
			@Value("${lumio.jobs.recruitee-url:https://%s.recruitee.com}") String siteTemplate) {
		this.client = client;
		this.robots = robots;
		this.siteTemplate = siteTemplate;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.RECRUITEE;
	}

	@Override
	public Fetched fetch(String boardId) {
		String company = JobSourceAdapter.requireSlug(boardId, 63);
		if (company.contains(".") || company.contains("_")) throw new IllegalArgumentException("A Recruitee board is a subdomain.");
		String url = siteTemplate.formatted(company) + "/api/offers/";
		if (!robots.allowed(URI.create(url))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
		var response = client.get(url);
		List<JobListing> listings = map(response.body());
		String employer = null;
		for (JsonNode offer : response.body().path("offers")) {
			if (!text(offer, "company_name").isEmpty()) {
				employer = text(offer, "company_name");
				break;
			}
		}
		return new Fetched(listings, response.rateLimitResponses(), employer);
	}

	List<JobListing> map(JsonNode root) {
		List<JobListing> result = new ArrayList<>();
		for (JsonNode offer : JobSourceAdapter.requireArray(root.path("offers"))) {
			String status = text(offer, "status");
			if (!status.isEmpty() && !status.equals("published")) continue;
			String page = text(offer, "careers_url");
			String apply = text(offer, "careers_apply_url");
			result.add(new JobListing(text(offer, "id"), text(offer, "title"), location(offer), workMode(offer),
					JobSourceAdapter.employmentType(text(offer, "employment_type_code").replace('_', ' ')),
					String.join("\n", List.of(text(offer, "description"), text(offer, "requirements")).stream()
							.filter(part -> !part.isEmpty()).toList()),
					apply.isEmpty() ? page : apply, page.isEmpty() ? apply : page,
					JobSourceAdapter.date(text(offer, "published_at")), salary(offer.path("salary")), null,
					JobSourceAdapter.date(text(offer, "close_at"))));
		}
		return result;
	}

	private static String location(JsonNode offer) {
		List<String> places = new ArrayList<>();
		for (JsonNode location : offer.path("locations")) {
			places.add(JobSourceAdapter.place(text(location, "city"), text(location, "state"), text(location, "country")));
		}
		if (places.stream().allMatch(String::isEmpty)) {
			places = List.of(text(offer, "location").isEmpty()
					? JobSourceAdapter.place(text(offer, "city"), text(offer, "state_name"), text(offer, "country"))
					: text(offer, "location"));
		}
		return JobSourceAdapter.locations(places);
	}

	private static String workMode(JsonNode offer) {
		boolean remote = offer.path("remote").asBoolean(false);
		boolean hybrid = offer.path("hybrid").asBoolean(false);
		boolean onSite = offer.path("on_site").asBoolean(false);
		if (hybrid || (remote && onSite)) return "HYBRID";
		if (remote) return "REMOTE";
		return onSite ? "ONSITE" : "UNKNOWN";
	}

	/** Only a range Recruitee states with its currency; nothing is converted. */
	private static String salary(JsonNode salary) {
		return JobSourceAdapter.pay(text(salary, "currency"), number(text(salary, "min")), number(text(salary, "max")),
				text(salary, "period"));
	}

	private static long number(String value) {
		try {
			return value.isEmpty() ? 0 : Math.round(Double.parseDouble(value));
		}
		catch (NumberFormatException exception) {
			return 0;
		}
	}
}
