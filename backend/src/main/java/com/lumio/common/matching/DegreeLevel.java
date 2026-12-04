package com.lumio.common.matching;

import java.util.Optional;
import java.util.regex.Pattern;

/** Broad degree levels, ordered from lowest to highest. */
public enum DegreeLevel {
	DIPLOMA("(?i)\\bdiploma\\b"),
	BACHELOR("(?i)\\b(b\\.?\\s?tech|b\\.e\\.?|b\\.?\\s?sc|bca|b\\.?com|bba|bachelor(?:'s|’s|s)?|undergraduate degree|(?<!(?:master's|master’s|masters|doctoral) )degree in)(?![\\p{L}])"
			+ "|(?-i:\\bBE\\b(?=\\s*(?:/|\\(|,|degree\\b|in\\b|[A-Z]|$)))|(?-i:(?<=/)\\s?BE\\b)"),
	MASTER("(?i)\\b(m\\.?\\s?tech|m\\.e\\.?|m\\.?\\s?sc|mca|mba|master(?:'s|’s)|masters? (?:degree|of|in)|post[- ]?graduat(?:e|ion))(?![\\p{L}])"),
	DOCTORATE("(?i)\\b(ph\\.?\\s?d|doctorate)(?![\\p{L}])");

	private final Pattern pattern;

	DegreeLevel(String regex) {
		this.pattern = Pattern.compile(regex);
	}

	public boolean mentionedIn(String text) {
		return text != null && pattern.matcher(text).find();
	}

	/** Lowest level named in the text, which is the least a listing would accept. */
	public static Optional<DegreeLevel> lowestIn(String text) {
		for (DegreeLevel level : values()) if (level.mentionedIn(text)) return Optional.of(level);
		return Optional.empty();
	}

	/** Highest level named in the text, which is what a candidate holds. */
	public static Optional<DegreeLevel> highestIn(String text) {
		for (int index = values().length - 1; index >= 0; index--) {
			if (values()[index].mentionedIn(text)) return Optional.of(values()[index]);
		}
		return Optional.empty();
	}
}
