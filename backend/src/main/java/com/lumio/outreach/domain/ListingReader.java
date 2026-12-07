package com.lumio.outreach.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/** Reads what a styled email may quote from a job listing. */
public final class ListingReader {

	private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?])\\s+(?=[A-Z\"“])");
	private static final Pattern NOT_ABOUT_THE_TEAM = Pattern.compile("(?i)equal opportunity|discriminat|accommodat|"
			+ "background check|e-verify|apply|application|salary|compensation|benefit|visa|sponsor|recruit|agency|"
			+ "privacy|cookie|fraud|scam");
	private static final Pattern UNSAFE = Pattern.compile("@|https?://|www\\.|[\\[\\]{}<>|]");

	private ListingReader() {
	}

	/**
	 * A sentence in which the listing describes the employer or its team: one that starts with the employer's name,
	 * "We", "We're", "Our" or "At &lt;employer&gt;". Quoted as written; null when there is none. Hiring boilerplate
	 * (equal opportunity, benefits, how to apply) is skipped.
	 */
	public static String observation(String company, String description) {
		if (description == null || description.isBlank()) return null;
		String name = company == null ? "" : company.strip().replaceAll("\\s*\\(.*\\)$", "").toLowerCase(Locale.ROOT);
		String firstWord = name.isEmpty() ? "" : name.split("\\s+")[0];
		for (String line : description.split("\\R")) {
			String clean = line.strip().replaceFirst("^[-*•·\\u2022]+\\s*", "").replaceAll("\\s+", " ");
			for (String sentence : SENTENCE_END.split(clean)) {
				String candidate = sentence.strip();
				if (usable(candidate) && aboutTheEmployer(candidate, name, firstWord)) {
					return candidate.matches(".*[.!?]$") ? candidate : candidate + ".";
				}
			}
		}
		return null;
	}

	private static boolean usable(String sentence) {
		int words = DraftText.words(sentence);
		return sentence.length() >= 30 && sentence.length() <= 220 && words >= 6 && words <= 40
				&& !UNSAFE.matcher(sentence).find() && !NOT_ABOUT_THE_TEAM.matcher(sentence).find()
				&& !sentence.endsWith(":") && !sentence.endsWith("?");
	}

	private static boolean aboutTheEmployer(String sentence, String name, String firstWord) {
		String lower = sentence.toLowerCase(Locale.ROOT);
		if (lower.startsWith("we ") || lower.startsWith("we're ") || lower.startsWith("we’re ") || lower.startsWith("our ")) {
			return true;
		}
		if (name.isEmpty()) return false;
		return lower.startsWith(name + " ") || (firstWord.length() >= 4 && lower.startsWith(firstWord + " "))
				|| lower.startsWith("at " + name) || (firstWord.length() >= 4 && lower.startsWith("at " + firstWord));
	}
}
