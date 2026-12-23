package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * A Zoho Recruit careers site ({@code {company}.zohorecruit.in/jobs/Careers}), read from the job data in its public
 * pages: the list names every opening, and each opening's own page holds its description, experience and date. It isn't
 * a documented API and can change; robots.txt is checked before each read. The board identifier is the host.
 *
 * <p>Filled or unpublished openings the site still shows are left out. A staffing agency's site is refused, because its
 * listings are for clients it doesn't name. Opening pages are large and rarely change, so each is read again only after
 * {@link #KEEP_DETAILS}; the list, which decides what is still open, is read every time.
 */
@Component
public class ZohoRecruitAdapter implements JobSourceAdapter {

	/** Openings read one by one in a sync, at most; a larger board fails rather than being partly read. */
	static final int MAX_DETAILS = 300;
	static final Duration KEEP_DETAILS = Duration.ofDays(3);
	private static final int MAX_KEPT = 5000;
	private static final Pattern HOST = Pattern.compile("[a-z0-9][a-z0-9-]{0,62}\\.zohorecruit\\.(?:in|com)");
	private static final Pattern INPUT = Pattern.compile("<input\\b[^>]*>", Pattern.CASE_INSENSITIVE);
	private static final Pattern LIST_ID = Pattern.compile("\\bid=\"jobs\"");
	private static final Pattern VALUE = Pattern.compile("\\bvalue=\"([^\"]*)\"");
	private static final Pattern DETAIL = Pattern.compile("\\bvar jobs = JSON\\.parse\\('((?:[^'\\\\]|\\\\.)*+)'\\)", Pattern.DOTALL);
	private static final Pattern ORG_TYPE = Pattern.compile("\"org_info\":\\{[^}]*\"type\":\"([^\"]*)\"");
	private static final Pattern SITE_NAME = Pattern.compile("property=\"og:site_name\" content=\"([^\"]{1,200})\"");

	private record Kept(JobListing listing, Instant readAt) { }

	private final WebPageFetcher pages;
	private final ObjectMapper mapper;
	private final Clock clock;
	private final String siteTemplate;
	private final Map<String, Kept> kept = java.util.Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Kept> eldest) {
			return size() > MAX_KEPT;
		}
	});

	/** {@code siteTemplate} has one {@code %s} for the host. */
	public ZohoRecruitAdapter(WebPageFetcher pages, ObjectMapper mapper, Clock clock,
			@Value("${lumio.jobs.zoho-recruit-url:https://%s}") String siteTemplate) {
		this.pages = pages;
		this.mapper = mapper;
		this.clock = clock;
		this.siteTemplate = siteTemplate;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.ZOHO_RECRUIT;
	}

	@Override
	public Fetched fetch(String boardId) {
		return fetch(boardId, false);
	}

	@Override
	public Fetched fetch(String boardId, boolean indiaOnly) {
		String host = boardId == null ? "" : boardId.strip();
		if (!HOST.matcher(host).matches()) throw new IllegalArgumentException("A Zoho Recruit board is {company}.zohorecruit.in.");
		String site = siteTemplate.formatted(host) + "/jobs/Careers";
		String html = pages.fetch(URI.create(site)).html();
		if (JobSourceAdapter.noindex(html)) throw new ProviderException("NOINDEX", 0);
		Matcher organisation = ORG_TYPE.matcher(attribute(html));
		if (organisation.find() && organisation.group(1).equalsIgnoreCase("staffing")) {
			throw new ProviderException("STAFFING_AGENCY", 0);
		}
		List<JsonNode> open = new ArrayList<>();
		for (JsonNode job : list(html)) {
			boolean filled = job.path("Is_Locked").asBoolean(false) || !job.path("Publish").asBoolean(true);
			if (filled || !text(job, "id").matches("\\d{1,30}")) continue;
			if (!indiaOnly || country(job).isEmpty() || country(job).equalsIgnoreCase("India")) open.add(job);
		}
		if (open.size() > MAX_DETAILS) throw new ProviderException("TOO_MANY_POSTINGS", 0);
		List<JobListing> listings = new ArrayList<>();
		for (JsonNode job : open) {
			String page = site + "/" + text(job, "id");
			JobListing listing = read(job, page);
			if (listing != null) listings.add(listing);
		}
		Matcher name = SITE_NAME.matcher(html);
		return new Fetched(listings, 0, name.find() ? attribute(name.group(1)).strip() : null);
	}

	/** The openings the list page carries. A page without them is an error, never an empty board. */
	private JsonNode list(String html) {
		Matcher inputs = INPUT.matcher(html);
		while (inputs.find()) {
			if (!LIST_ID.matcher(inputs.group()).find()) continue;
			Matcher value = VALUE.matcher(inputs.group());
			if (value.find()) return JobSourceAdapter.requireArray(json(attribute(value.group(1))));
		}
		throw new ProviderException("Invalid provider response", 0);
	}

	/** One opening with its own page's data, or null when that page is gone. */
	private JobListing read(JsonNode job, String page) {
		Kept known = kept.get(page);
		if (known != null && known.readAt().plus(KEEP_DETAILS).isAfter(clock.instant())) return known.listing();
		String html;
		try {
			html = pages.fetch(URI.create(page)).html();
		}
		catch (ProviderException exception) {
			if (List.of("HTTP_404", "HTTP_410").contains(exception.getMessage())) return null;
			throw exception;
		}
		Matcher matcher = DETAIL.matcher(html);
		if (!matcher.find()) throw new ProviderException("Invalid provider response", 0);
		JobListing listing = map(job, JobSourceAdapter.requireArray(json(script(matcher.group(1)))).path(0), page);
		kept.put(page, new Kept(listing, clock.instant()));
		return listing;
	}

	private JobListing map(JsonNode job, JsonNode detail, String page) {
		String title = text(detail, "Posting_Title").isEmpty() ? text(job, "Posting_Title") : text(detail, "Posting_Title");
		JsonNode placed = country(detail).isEmpty() ? job : detail;
		String type = JobSourceAdapter.employmentType(text(detail, "Job_Type").isEmpty() ? text(job, "Job_Type") : text(detail, "Job_Type"));
		return new JobListing(text(job, "id"), title,
				JobSourceAdapter.place(either(placed, "City"), either(placed, "State"), country(placed)),
				detail.path("Remote_Job").asBoolean(job.path("Remote_Job").asBoolean(false)) ? "REMOTE" : "UNKNOWN", type,
				JobSourceAdapter.experienceLine(text(detail, "Work_Experience")) + text(detail, "Job_Description"), page, page,
				JobSourceAdapter.date(text(detail, "Date_Opened")), null);
	}

	private static String country(JsonNode job) {
		return either(job, "Country");
	}

	/** Some sites number their address fields, as in Country1. */
	private static String either(JsonNode job, String field) {
		return text(job, field).isEmpty() ? text(job, field + "1") : text(job, field);
	}

	private JsonNode json(String value) {
		try {
			return mapper.readTree(value);
		}
		catch (RuntimeException exception) {
			throw new ProviderException("Invalid provider response", 0);
		}
	}

	private static String attribute(String value) {
		return value.replace("&#34;", "\"").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
				.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
	}

	/** The text a JavaScript string literal stands for. */
	static String script(String literal) {
		StringBuilder text = new StringBuilder(literal.length());
		for (int i = 0; i < literal.length(); i++) {
			char c = literal.charAt(i);
			if (c != '\\' || i + 1 == literal.length()) {
				text.append(c);
				continue;
			}
			char escaped = literal.charAt(++i);
			int digits = escaped == 'x' ? 2 : escaped == 'u' ? 4 : 0;
			if (digits > 0 && i + digits < literal.length() && literal.substring(i + 1, i + 1 + digits).matches("[0-9a-fA-F]+")) {
				text.append((char) Integer.parseInt(literal.substring(i + 1, i + 1 + digits), 16));
				i += digits;
				continue;
			}
			text.append(switch (escaped) {
				case 'n' -> '\n';
				case 't' -> '\t';
				case 'r' -> '\r';
				case 'b' -> '\b';
				case 'f' -> '\f';
				default -> escaped;
			});
		}
		return text.toString();
	}
}
