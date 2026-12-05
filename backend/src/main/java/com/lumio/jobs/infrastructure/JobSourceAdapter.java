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

	record Fetched(List<JobListing> listings, int rateLimitResponses) { }

	static String text(JsonNode node, String name) {
		JsonNode value = node.path(name);
		return value.isMissingNode() || value.isNull() ? "" : value.asString("").strip();
	}

	static String segment(String value) {
		return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
	}

	/** An unreadable payload is not evidence that every listing closed. */
	static JsonNode requireArray(JsonNode node) {
		if (!node.isArray()) throw new ProviderException("Invalid provider response", 0);
		return node;
	}

	static Instant timestamp(String value) {
		if (value == null || value.isBlank()) return null;
		try {
			return OffsetDateTime.parse(value).toInstant();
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
