package com.lumio.jobs.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The robots.txt rules that apply to one crawler, read as RFC 9309 describes:
 * the group naming the crawler's product token wins over {@code *}, the longest
 * matching path rule decides, and an equally long Allow beats Disallow.
 */
public final class RobotsRules {

	private static final RobotsRules ALLOW_ALL = new RobotsRules(List.of(), 0);
	private static final RobotsRules DISALLOW_ALL = new RobotsRules(List.of(new Rule("/", false)), 0);
	/** A site asking for more than this between requests is honoured at this ceiling by never syncing faster. */
	public static final long MAX_CRAWL_DELAY_MILLIS = 60_000;

	private final List<Rule> rules;
	private final long crawlDelayMillis;

	private RobotsRules(List<Rule> rules, long crawlDelayMillis) {
		this.rules = rules;
		this.crawlDelayMillis = crawlDelayMillis;
	}

	/** No robots.txt (404 and other client errors): everything may be fetched. */
	public static RobotsRules allowAll() {
		return ALLOW_ALL;
	}

	/** robots.txt could not be read (server error, timeout): nothing may be fetched. */
	public static RobotsRules disallowAll() {
		return DISALLOW_ALL;
	}

	public static RobotsRules parse(String text, String productToken) {
		String token = productToken.toLowerCase(Locale.ROOT);
		List<Group> groups = new ArrayList<>();
		Group current = null;
		boolean readingAgents = false;
		for (String rawLine : (text == null ? "" : text).split("\\r?\\n|\\r")) {
			String line = rawLine.replaceFirst("#.*", "").strip();
			int colon = line.indexOf(':');
			if (colon < 0) continue;
			String key = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
			String value = line.substring(colon + 1).strip();
			if (key.equals("user-agent")) {
				if (!readingAgents) {
					current = new Group();
					groups.add(current);
					readingAgents = true;
				}
				current.agents.add(value.toLowerCase(Locale.ROOT));
				continue;
			}
			readingAgents = false;
			if (current == null) continue;
			switch (key) {
				case "allow" -> { if (!value.isEmpty()) current.rules.add(new Rule(value, true)); }
				case "disallow" -> { if (!value.isEmpty()) current.rules.add(new Rule(value, false)); }
				case "crawl-delay" -> current.crawlDelayMillis = delay(value);
				default -> { }
			}
		}
		List<Rule> named = new ArrayList<>();
		List<Rule> wildcard = new ArrayList<>();
		long namedDelay = -1;
		long wildcardDelay = -1;
		boolean namedGroup = false;
		for (Group group : groups) {
			if (group.agents.stream().anyMatch(agent -> !agent.isEmpty() && !agent.equals("*") && token.startsWith(agent))) {
				named.addAll(group.rules);
				namedGroup = true;
				namedDelay = Math.max(namedDelay, group.crawlDelayMillis);
			}
			else if (group.agents.contains("*")) {
				wildcard.addAll(group.rules);
				wildcardDelay = Math.max(wildcardDelay, group.crawlDelayMillis);
			}
		}
		// A group naming this crawler replaces the "*" group entirely, even if it is empty.
		long delayMillis = Math.max(0, namedGroup ? namedDelay : wildcardDelay);
		return new RobotsRules(namedGroup ? named : wildcard, delayMillis);
	}

	/** {@code pathAndQuery} is the raw path plus any query, starting with "/". */
	public boolean allows(String pathAndQuery) {
		String path = pathAndQuery == null || pathAndQuery.isEmpty() ? "/" : pathAndQuery;
		Rule best = null;
		for (Rule rule : rules) {
			if (!rule.matches(path)) continue;
			if (best == null || rule.length() > best.length() || (rule.length() == best.length() && rule.allow())) best = rule;
		}
		return best == null || best.allow();
	}

	public long crawlDelayMillis() {
		return Math.min(crawlDelayMillis, MAX_CRAWL_DELAY_MILLIS);
	}

	private static long delay(String value) {
		try {
			return (long) (Double.parseDouble(value) * 1000);
		}
		catch (NumberFormatException exception) {
			return 0;
		}
	}

	private static final class Group {
		private final List<String> agents = new ArrayList<>();
		private final List<Rule> rules = new ArrayList<>();
		private long crawlDelayMillis = -1;
	}

	private record Rule(String path, boolean allow, Pattern pattern) {

		Rule(String path, boolean allow) {
			this(path, allow, compile(path));
		}

		boolean matches(String target) {
			return pattern.matcher(target).lookingAt();
		}

		int length() {
			return path.length();
		}

		/** "*" matches any run of characters and a trailing "$" anchors the end. */
		private static Pattern compile(String path) {
			boolean anchored = path.endsWith("$");
			String body = anchored ? path.substring(0, path.length() - 1) : path;
			StringBuilder regex = new StringBuilder();
			for (String part : body.split("\\*", -1)) {
				if (!regex.isEmpty()) regex.append(".*");
				regex.append(Pattern.quote(part));
			}
			return Pattern.compile(regex + (anchored ? "$" : ""));
		}
	}
}
