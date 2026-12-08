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

/**
 * Adzuna's job search API ({@code /v1/api/jobs/{country}/search/{page}}), which needs the operator's own app id and
 * key ({@code LUMIO_ADZUNA_APP_ID}, {@code LUMIO_ADZUNA_APP_KEY}). Without them nothing is fetched. The board
 * identifier is a search: {@code all}, {@code keywords} or {@code keywords@place}. A sync reads the newest listings of
 * the last 30 days, up to {@link #MAX_PAGES} pages. Adzuna returns only a snippet of each description and every listing
 * must be credited to Adzuna with a link (docs/job-sources.md). Its salary figures may be Adzuna's own estimates, so
 * they are never shown.
 */
@Component
public class AdzunaAdapter implements JobSourceAdapter {

	static final int PAGE_SIZE = 50;
	static final int MAX_PAGES = 10;

	private final ProviderClient client;
	private final String baseUrl;
	private final String appId;
	private final String appKey;
	private final String country;

	public AdzunaAdapter(ProviderClient client, @Value("${lumio.jobs.adzuna.url:https://api.adzuna.com}") String baseUrl,
			@Value("${lumio.jobs.adzuna.app-id:}") String appId, @Value("${lumio.jobs.adzuna.app-key:}") String appKey,
			@Value("${lumio.jobs.adzuna.country:in}") String country) {
		this.client = client;
		this.baseUrl = baseUrl;
		this.appId = appId == null ? "" : appId.strip();
		this.appKey = appKey == null ? "" : appKey.strip();
		this.country = country == null || !country.strip().matches("[a-z]{2}") ? "in" : country.strip();
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.ADZUNA;
	}

	public boolean configured() {
		return !appId.isEmpty() && !appKey.isEmpty();
	}

	@Override
	public Fetched fetch(String boardId) {
		Search search = Search.parse(boardId);
		if (!configured()) throw new ProviderException("NOT_CONFIGURED", 0);
		List<JobListing> result = new ArrayList<>();
		int rateLimited = 0;
		for (int page = 1; page <= MAX_PAGES; page++) {
			String url = baseUrl + "/v1/api/jobs/" + country + "/search/" + page + "?app_id=" + JobSourceAdapter.segment(appId)
					+ "&app_key=" + JobSourceAdapter.segment(appKey) + "&results_per_page=" + PAGE_SIZE
					+ "&max_days_old=30&sort_by=date&content-type=application/json"
					+ (search.keywords().isEmpty() ? "" : "&what=" + JobSourceAdapter.segment(search.keywords()))
					+ (search.place().isEmpty() ? "" : "&where=" + JobSourceAdapter.segment(search.place()));
			var response = client.get(url);
			rateLimited += response.rateLimitResponses();
			List<JobListing> listings = map(response.body());
			result.addAll(listings);
			long count = response.body().path("count").asLong(0);
			if (listings.size() < PAGE_SIZE || (long) page * PAGE_SIZE >= count) break;
		}
		return new Fetched(result, rateLimited);
	}

	List<JobListing> map(JsonNode root) {
		List<JobListing> result = new ArrayList<>();
		for (JsonNode row : JobSourceAdapter.requireArray(root.path("results"))) {
			String url = text(row, "redirect_url");
			result.add(new JobListing(text(row, "id"), plain(text(row, "title")), text(row.path("location"), "display_name"),
					"UNKNOWN", employmentType(text(row, "contract_type"), text(row, "contract_time")), text(row, "description"),
					url, url, JobSourceAdapter.date(text(row, "created")), null, text(row.path("company"), "display_name")));
		}
		return result;
	}

	private static String employmentType(String contractType, String contractTime) {
		if ("contract".equalsIgnoreCase(contractType)) return "CONTRACT";
		String time = JobSourceAdapter.employmentType(contractTime.replace('_', ' '));
		return "UNKNOWN".equals(time) ? JobSourceAdapter.employmentType(contractType) : time;
	}

	/** Search results mark the matched words with tags; titles are plain text. */
	static String plain(String title) {
		return title.replaceAll("<[^>]*>", "").strip();
	}

	/** {@code all}, {@code keywords} or {@code keywords@place}. */
	record Search(String keywords, String place) {

		static Search parse(String boardId) {
			String value = boardId == null ? "" : boardId.strip();
			if (value.isEmpty() || value.length() > 120 || !value.matches("[\\p{L}\\p{N} +#.,/&'-]+(@[\\p{L}\\p{N} ,.'-]+)?")) {
				throw new IllegalArgumentException("A search feed's board is all, keywords, or keywords@place.");
			}
			if (value.equalsIgnoreCase("all")) return new Search("", "");
			int at = value.indexOf('@');
			String keywords = (at < 0 ? value : value.substring(0, at)).strip();
			String place = at < 0 ? "" : value.substring(at + 1).strip();
			return new Search(keywords.equalsIgnoreCase("all") ? "" : keywords, place.toLowerCase(Locale.ROOT).equals("india") ? "" : place);
		}
	}
}
