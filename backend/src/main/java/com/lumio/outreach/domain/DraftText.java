package com.lumio.outreach.domain;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A subject line and a plain-text body. */
public record DraftText(String subject, String body) {

	private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+(?:['’.\\-&][\\p{L}\\p{N}]+)*");
	private static final Pattern SUBJECT = Pattern.compile("(?i)^[*_#\\s]{0,3}subject\\s*:[*_\\s]{0,3}(.+?)[*_\\s]{0,3}$");

	/**
	 * Reads a model's reply: "Subject: ..." on the first line, then the body. Code fences and surrounding blank lines
	 * are dropped. Returns null when there is no body.
	 */
	public static DraftText parse(String reply) {
		if (reply == null) return null;
		String text = reply.strip().replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("\\s*```$", "").strip();
		String subject = null;
		int newline = text.indexOf('\n');
		String first = newline < 0 ? text : text.substring(0, newline);
		Matcher matcher = SUBJECT.matcher(first.strip());
		if (matcher.matches()) {
			subject = matcher.group(1).strip();
			text = newline < 0 ? "" : text.substring(newline + 1).strip();
		}
		if (text.isBlank()) return null;
		return new DraftText(subject == null || subject.isBlank() ? null : clip(subject, 200), text);
	}

	/** Words in a text: "B.Tech", "don't" and "40%" count once each; bullets and punctuation don't count. */
	public static int words(String text) {
		if (text == null) return 0;
		Matcher matcher = WORD.matcher(text);
		int count = 0;
		while (matcher.find()) count++;
		return count;
	}

	public int words() {
		return words(body);
	}

	private static String clip(String value, int max) {
		return value.length() <= max ? value : value.substring(0, max);
	}
}
