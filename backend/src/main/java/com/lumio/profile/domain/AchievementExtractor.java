package com.lumio.profile.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Notable achievements from confirmed resume facts, with the measurable results each one states.
 *
 * <p>Achievement entries and accomplishments are always kept. Responsibilities and project contributions
 * are kept only when they state a result such as a percentage, an amount or a count. Nothing is reworded:
 * an outreach email may quote these lines because the candidate confirmed them.
 */
public final class AchievementExtractor {

	public static final int MAX_ACHIEVEMENTS = 20;
	public static final int MAX_LENGTH = 300;

	/** {@code notable} lines are kept even without a measurable result. */
	public record Line(String text, String origin, boolean notable) { }

	public record Achievement(String id, String text, String origin, List<String> metrics) {
		public boolean measurable() {
			return !metrics.isEmpty();
		}
	}

	private static final String NUMBER = "\\d[\\d,]*(?:\\.\\d+)?";
	private static final List<Pattern> METRICS = List.of(
			Pattern.compile(NUMBER + "\\s?%"),
			Pattern.compile("(?i)" + NUMBER + "\\s?percent\\b"),
			Pattern.compile("(?i)\\b" + NUMBER + "\\s?[x×](?![\\p{L}\\d])"),
			Pattern.compile("(?i)(?:₹|\\bRs\\.?|\\bINR|\\$|\\bUSD|€|£)\\s?" + NUMBER
					+ "(?:\\s?(?:k|m|bn|l|lakhs?|crores?|cr|million|billion)\\b)?"),
			Pattern.compile("(?i)\\b" + NUMBER + "\\s?(?:lakhs?|crores?|cr|lpa)\\b"),
			Pattern.compile("(?i)\\b" + NUMBER + "\\s?[km]?\\+?\\s(?:users|customers|clients|students|members|downloads"
					+ "|installs|requests|transactions|orders|records|rows|leads|visitors|participants|teams|people"
					+ "|engineers|employees|projects|apps|services|apis|endpoints|queries|hours|hrs|days|weeks|months"
					+ "|minutes|mins|seconds|secs|ms|milliseconds|gb|tb|mb|qps|rps|tickets|bugs|tests|stars|lines"
					+ "|schools|colleges|cities|countries|sessions|signups|sign-ups|subscribers|followers|views)\\b"),
			Pattern.compile("(?i)\\b(?:top|rank(?:ed)?)\\s#?" + NUMBER + "\\b"),
			Pattern.compile("(?i)\\b\\d+(?:st|nd|rd|th)\\s(?:place|rank|position|prize)\\b"),
			Pattern.compile("(?i)\\b(?:AIR|all india rank)\\s?" + NUMBER + "\\b"));

	public List<Achievement> extract(List<Line> lines) {
		record Found(int order, Achievement achievement) { }
		List<Found> found = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>();
		for (Line line : lines) {
			if (line.text() == null || line.text().isBlank()) continue;
			String text = clip(line.text().strip().replaceAll("\\s+", " "));
			if (!seen.add(text.toLowerCase(Locale.ROOT))) continue;
			List<String> metrics = metrics(text);
			if (!line.notable() && metrics.isEmpty()) continue;
			found.add(new Found(found.size(), new Achievement(id(text), text, line.origin(), metrics)));
		}
		// Measurable results first, otherwise in resume order.
		found.sort(Comparator.comparing((Found f) -> !f.achievement().measurable()).thenComparingInt(Found::order));
		return found.stream().limit(MAX_ACHIEVEMENTS).map(Found::achievement).toList();
	}

	/** The measurable results a line states, as written. */
	public static List<String> metrics(String text) {
		Set<String> values = new LinkedHashSet<>();
		for (Pattern pattern : METRICS) {
			Matcher matcher = pattern.matcher(text);
			while (matcher.find()) values.add(matcher.group().strip());
		}
		return List.copyOf(values);
	}

	/** A stable identifier, so a candidate's choice to hide a line survives a new confirmation. */
	public static String id(String text) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256")
					.digest(text.strip().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash).substring(0, 12);
		}
		catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException(impossible);
		}
	}

	private static String clip(String text) {
		return text.length() <= MAX_LENGTH ? text : text.substring(0, MAX_LENGTH - 1).strip() + "…";
	}
}
