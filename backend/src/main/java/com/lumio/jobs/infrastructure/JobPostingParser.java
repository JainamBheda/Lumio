package com.lumio.jobs.infrastructure;

import static com.lumio.jobs.infrastructure.JobSourceAdapter.text;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads schema.org {@code JobPosting} records that careers pages embed as JSON-LD
 * for search engines. Only fields the page states are used: a missing location,
 * work mode or pay stays unknown, and a posting past {@code validThrough} is left out.
 */
@Component
public class JobPostingParser {

	private static final Pattern JSON_LD = Pattern.compile(
			"<script[^>]*type\\s*=\\s*[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
	private static final Pattern HREF = Pattern.compile("<a\\b[^>]*\\bhref\\s*=\\s*[\"']([^\"'#]+)[\"']",
			Pattern.CASE_INSENSITIVE);
	/** Paths that usually hold one opening, such as /careers/backend-engineer or /jobs/123. */
	private static final Pattern JOB_PATH = Pattern.compile(
			"(?i)/(?:jobs?|careers?|positions?|openings?|vacanc(?:y|ies)|opportunit(?:y|ies)|roles?)/[^/?#]+/?$");

	private final ObjectMapper mapper;

	public JobPostingParser(ObjectMapper mapper) {
		this.mapper = mapper;
	}

	/** Postings on a page, in page order, without duplicates. */
	public List<JobListing> parse(String html, URI page, Instant now) {
		List<String> blocks = new ArrayList<>();
		Matcher matcher = JSON_LD.matcher(html == null ? "" : html);
		while (matcher.find()) blocks.add(matcher.group(1));
		return parseBlocks(blocks, page, now);
	}

	/** Postings in {@code application/ld+json} blocks already taken from a page (by the site crawl), in order. */
	public List<JobListing> parseBlocks(List<String> blocks, URI page, Instant now) {
		List<JobListing> result = new ArrayList<>();
		Set<String> ids = new LinkedHashSet<>();
		for (String block : blocks) {
			JsonNode root;
			try {
				root = mapper.readTree(block == null ? "" : block.strip());
			}
			catch (RuntimeException exception) {
				// A broken block elsewhere on the page does not hide valid ones.
				continue;
			}
			List<JsonNode> postings = new ArrayList<>();
			collect(root, postings, 0);
			for (JsonNode posting : postings) {
				JobListing listing = listing(posting, page, now);
				if (listing != null && ids.add(listing.externalId())) result.add(listing);
			}
		}
		return result;
	}

	/** Same-site links that look like individual job pages, for index pages without structured data. */
	public List<URI> jobLinks(String html, URI page) {
		Set<URI> links = new LinkedHashSet<>();
		Matcher matcher = HREF.matcher(html == null ? "" : html);
		while (matcher.find()) {
			try {
				URI link = page.resolve(matcher.group(1).strip().replace("&amp;", "&"));
				if (link.getHost() == null || !link.getHost().equalsIgnoreCase(page.getHost())) continue;
				URI clean = new URI(link.getScheme(), link.getRawAuthority(), link.getRawPath(), null, null);
				if (clean.getRawPath() != null && JOB_PATH.matcher(clean.getRawPath()).find()
						&& !sameDocument(clean, page)) {
					links.add(URI.create(clean.toString()));
				}
			}
			catch (IllegalArgumentException | java.net.URISyntaxException exception) {
				// Not a usable link.
			}
		}
		return new ArrayList<>(links);
	}

	private static boolean sameDocument(URI link, URI page) {
		String a = link.getRawPath().replaceAll("/+$", "");
		String b = page.getRawPath() == null ? "" : page.getRawPath().replaceAll("/+$", "");
		return a.equalsIgnoreCase(b);
	}

	private static void collect(JsonNode node, List<JsonNode> postings, int depth) {
		if (node == null || depth > 6) return;
		if (node.isArray()) {
			node.forEach(item -> collect(item, postings, depth + 1));
			return;
		}
		if (!node.isObject()) return;
		if (isJobPosting(node.path("@type"))) postings.add(node);
		collect(node.path("@graph"), postings, depth + 1);
		collect(node.path("itemListElement"), postings, depth + 1);
		collect(node.path("item"), postings, depth + 1);
	}

	private static boolean isJobPosting(JsonNode type) {
		if (type.isArray()) {
			for (JsonNode item : type) if (isJobPosting(item)) return true;
			return false;
		}
		String value = type.asString("");
		return value.equals("JobPosting") || value.endsWith("/JobPosting");
	}

	private JobListing listing(JsonNode posting, URI page, Instant now) {
		String title = text(posting, "title");
		if (title.isEmpty()) return null;
		Instant validThrough = date(text(posting, "validThrough"));
		if (validThrough != null && !validThrough.isAfter(now)) return null;
		String url = absolute(text(posting, "url"), page);
		if (url == null) url = page.toString();
		String location = location(posting);
		boolean remote = text(posting, "jobLocationType").toUpperCase(Locale.ROOT).contains("TELECOMMUTE");
		String identifier = posting.path("identifier").isObject()
				? text(posting.path("identifier"), "value") : text(posting, "identifier");
		// Several postings on one page share its address, so their content identifies them.
		String externalId = !identifier.isEmpty() ? "id:" + identifier
				: !url.equals(page.toString()) ? "url:" + url : "hash:" + hash(title + "|" + location);
		return new JobListing(clip(externalId, 240), title, location, remote ? "REMOTE" : "UNKNOWN",
				JobSourceAdapter.employmentType(String.join(" ", values(posting.path("employmentType")))),
				text(posting, "description"), url, url, date(text(posting, "datePosted")), pay(posting.path("baseSalary")),
				null, validThrough);
	}

	/** Every stated place, plus the countries a remote role accepts applicants from. */
	private static String location(JsonNode posting) {
		List<String> places = new ArrayList<>();
		for (JsonNode place : items(posting.path("jobLocation"))) {
			JsonNode address = place.path("address");
			if (address.isString()) {
				places.add(address.asString(""));
				continue;
			}
			List<String> parts = new ArrayList<>();
			for (String field : List.of("addressLocality", "addressRegion")) parts.add(text(address, field));
			parts.add(country(address.path("addressCountry")));
			places.add(String.join(", ", parts.stream().filter(part -> !part.isBlank()).toList()));
		}
		for (JsonNode requirement : items(posting.path("applicantLocationRequirements"))) places.add(country(requirement));
		return JobSourceAdapter.locations(places);
	}

	/** ISO codes for India become its name, so India-only sources recognise them. */
	private static String country(JsonNode node) {
		String value = node.isObject() ? text(node, "name") : node.asString("").strip();
		return switch (value.toUpperCase(Locale.ROOT)) {
			case "IN", "IND" -> "India";
			default -> value;
		};
	}

	private static String pay(JsonNode salary) {
		if (!salary.isObject()) return null;
		JsonNode value = salary.path("value");
		String currency = text(salary, "currency");
		if (value.isNumber()) return JobSourceAdapter.pay(currency, value.asLong(), 0, text(salary, "unitText"));
		long min = number(value.path("minValue"));
		long max = number(value.path("maxValue"));
		if (min <= 0 && max <= 0) min = number(value.path("value"));
		String unit = text(value, "unitText").isEmpty() ? text(salary, "unitText") : text(value, "unitText");
		return JobSourceAdapter.pay(currency, min, max, unit);
	}

	private static long number(JsonNode node) {
		if (node.isNumber()) return node.asLong();
		try {
			return node.isString() ? (long) Double.parseDouble(node.asString("").replace(",", "")) : 0;
		}
		catch (NumberFormatException exception) {
			return 0;
		}
	}

	private static List<JsonNode> items(JsonNode node) {
		List<JsonNode> items = new ArrayList<>();
		if (node.isArray()) node.forEach(items::add);
		else if (!node.isMissingNode() && !node.isNull()) items.add(node);
		return items;
	}

	private static List<String> values(JsonNode node) {
		return items(node).stream().map(item -> item.asString("")).toList();
	}

	/** Full timestamps, or a plain date read as the start of that day in UTC. */
	private static Instant date(String value) {
		Instant instant = JobSourceAdapter.timestamp(value);
		if (instant != null || value == null || value.isBlank()) return instant;
		try {
			return LocalDate.parse(value.strip().substring(0, Math.min(10, value.strip().length())))
					.atStartOfDay(ZoneOffset.UTC).toInstant();
		}
		catch (java.time.DateTimeException exception) {
			return null;
		}
	}

	private static String absolute(String value, URI page) {
		if (value.isEmpty()) return null;
		try {
			URI resolved = page.resolve(value);
			return List.of("http", "https").contains(String.valueOf(resolved.getScheme()).toLowerCase(Locale.ROOT))
					? resolved.toString() : null;
		}
		catch (IllegalArgumentException exception) {
			return null;
		}
	}

	private static String hash(String value) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.toLowerCase(Locale.ROOT)
					.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest, 0, 16);
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private static String clip(String value, int limit) {
		return value.length() <= limit ? value : value.substring(0, limit);
	}
}
