package com.lumio.jobs.infrastructure;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.JsonNode;

/** Reads one provider's public job board API. */
public interface JobSourceAdapter {

	JobSourceType type();

	Fetched fetch(String boardId);

	/**
	 * Reads a board for a source limited to openings in India. Providers that need one request per listing for its
	 * description read only the listings that can be in India; the ingestion filter still decides. Others read
	 * everything.
	 */
	default Fetched fetch(String boardId, boolean indiaOnly) {
		return fetch(boardId);
	}

	/** {@code employer} is the company name the provider gives for the board, or null when it gives none. */
	record Fetched(List<JobListing> listings, int rateLimitResponses, String employer) {

		public Fetched(List<JobListing> listings, int rateLimitResponses) {
			this(listings, rateLimitResponses, null);
		}
	}

	/** Board identifiers that are a provider's account name: letters, digits, dots, dashes and underscores. */
	static String requireSlug(String boardId, int max) {
		if (boardId == null || !boardId.matches("[A-Za-z0-9][A-Za-z0-9._-]*") || boardId.length() > max) {
			throw new IllegalArgumentException("This provider's board identifier is its account name, such as acme.");
		}
		return boardId;
	}

	/**
	 * A date the way providers write them: ISO 8601 with an offset, a date alone (read as midnight UTC), a local
	 * date-time (read as UTC) or {@code 2026-12-03 13:26:40 UTC}. Null when it is none of these.
	 */
	static Instant date(String value) {
		if (value == null || value.isBlank()) return null;
		String text = value.strip();
		Instant parsed = timestamp(text);
		if (parsed != null) return parsed;
		try {
			if (text.matches("\\d{4}-\\d{2}-\\d{2}")) return java.time.LocalDate.parse(text).atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
			String local = text.replaceFirst("\\s+UTC$", "").replace(' ', 'T');
			if (local.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d{1,9})?)?")) {
				return java.time.LocalDateTime.parse(local).toInstant(java.time.ZoneOffset.UTC);
			}
		}
		catch (java.time.format.DateTimeParseException exception) {
			return null;
		}
		return null;
	}

	static String text(JsonNode node, String name) {
		JsonNode value = node.path(name);
		return value.isMissingNode() || value.isNull() ? "" : value.asString("").strip();
	}

	static String segment(String value) {
		return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
	}

	/**
	 * Whether a page asks not to be listed by search sites ({@code <meta name="robots" content="noindex">}). An employer
	 * that says so doesn't want its openings on a job site either, whatever robots.txt allows.
	 */
	static boolean noindex(String html) {
		var tags = java.util.regex.Pattern.compile("(?i)<meta\\b[^>]*>").matcher(html == null ? "" : html);
		while (tags.find()) {
			String tag = tags.group().toLowerCase(Locale.ROOT);
			if (tag.matches("(?s).*\\bname\\s*=\\s*[\"']?robots\\b.*") && tag.matches("(?s).*\\b(noindex|none)\\b.*")) return true;
		}
		return false;
	}

	/** An unreadable payload is not evidence that every listing closed. */
	static JsonNode requireArray(JsonNode node) {
		if (!node.isArray()) throw new ProviderException("Invalid provider response", 0);
		return node;
	}

	static Instant timestamp(String value) {
		if (value == null || value.isBlank()) return null;
		try {
			return OffsetDateTime.parse(value.strip()).toInstant();
		}
		catch (java.time.format.DateTimeParseException exception) {
			return null;
		}
	}

	/** Distinct non-blank locations, primary first. */
	static String locations(List<String> values) {
		Set<String> unique = new LinkedHashSet<>();
		for (String value : values) if (value != null && !value.isBlank()) unique.add(value.strip());
		return String.join("; ", unique);
	}

	/** "City, Region, Country" from the non-blank parts, without repeating a part. */
	static String place(String... parts) {
		Set<String> unique = new LinkedHashSet<>();
		for (String part : parts) if (part != null && !part.isBlank()) unique.add(part.strip());
		return String.join(", ", unique);
	}

	static List<String> strings(JsonNode array, String field) {
		List<String> values = new ArrayList<>();
		array.forEach(item -> values.add(field == null ? item.asString("") : text(item, field)));
		return values;
	}

	static String workMode(String value) {
		String v = value == null ? "" : value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
		if (v.contains("HYBRID")) return "HYBRID";
		if (v.contains("REMOTE")) return "REMOTE";
		return v.contains("ONSITE") ? "ONSITE" : "UNKNOWN";
	}

	/**
	 * Pay exactly as a provider stated it: currency, amount or range and period.
	 * Null without a currency or a positive amount; nothing is converted.
	 */
	static String pay(String currency, long min, long max, String period) {
		if (currency == null || currency.isBlank() || (min <= 0 && max <= 0)) return null;
		java.text.NumberFormat number = java.text.NumberFormat.getIntegerInstance(Locale.ENGLISH);
		String amount = min > 0 && max > 0 && min != max ? number.format(min) + "–" + number.format(max)
				: number.format(Math.max(min, max));
		String unit = switch (period == null ? "" : period.toLowerCase(Locale.ROOT)) {
			case "yearly", "year" -> " a year";
			case "monthly", "month" -> " a month";
			case "weekly", "week" -> " a week";
			case "daily", "day" -> " a day";
			case "hourly", "hour" -> " an hour";
			default -> "";
		};
		return currency.strip().toUpperCase(Locale.ROOT) + " " + amount + unit;
	}

	/**
	 * The experience an employer states in its own field, as a line for the description, so matching reads it like any
	 * other requirement. Empty when the field says nothing usable.
	 */
	static String experienceLine(String value) {
		String text = value == null ? "" : value.replace("<", "&lt;").strip();
		if (text.isEmpty() || text.length() > 60 || !text.matches("(?i).*(\\d|fresher).*")) return "";
		if (text.matches("(?i)freshers?")) return "Experience: open to freshers\n";
		// "Fresher to 1 year" starts at none, not at one.
		text = text.replaceFirst("(?i)^freshers?\\s*(?:to|-|–|/|or)\\s*(?=\\d)", "0 - ");
		return "Experience: " + text + (text.matches("(?i).*\\b(years?|yrs?|months?|freshers?)\\b.*|.*\\d(years?|yrs?|months?)\\b.*") ? "" : " years") + "\n";
	}

	/** Maps only wording that clearly names an employment type; anything else stays UNKNOWN. */
	static String employmentType(String value) {
		String v = value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", " ").strip();
		if (v.matches(".*\\b(intern|internship|trainee|apprentice)\\b.*")) return "INTERNSHIP";
		if (v.matches(".*\\b(full ?time|fulltime|permanent)\\b.*")) return "FULL_TIME";
		if (v.matches(".*\\bpart ?time\\b.*|.*\\bparttime\\b.*")) return "PART_TIME";
		if (v.matches(".*\\b(contract|contractor|contractual|consultant)\\b.*")) return "CONTRACT";
		return v.matches(".*\\btemporary\\b.*") ? "OTHER" : "UNKNOWN";
	}
}
