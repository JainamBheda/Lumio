package com.lumio.resume.domain;

import java.util.Locale;

/** Clickable links that a document hides behind a label such as "GitHub". */
final class ResumeLinks {
	private ResumeLinks() { }

	/** Whether a web link should be written into the text because the line does not already show it. */
	static boolean hidden(String line, String url) {
		if (url == null || url.length() > 300 || !url.matches("(?i)https?://[^\\s|<>,]+")) return false;
		String address = url.toLowerCase(Locale.ROOT).replaceFirst("^https?://(?:www\\.)?", "").replaceFirst("/+$", "");
		return !line.toLowerCase(Locale.ROOT).contains(address);
	}
}
