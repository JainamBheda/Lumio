package com.lumio.profile.domain;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** A public profile address as application forms want it: complete, with https. */
public final class ProfileLink {

	public static final int MAX_LENGTH = 300;

	private ProfileLink() {
	}

	/**
	 * "linkedin.com/in/jo" becomes "https://linkedin.com/in/jo". Null for anything that isn't a web address, is too
	 * long, or isn't on {@code site} (or a subdomain of it) when one is given.
	 */
	public static String clean(String value, String site) {
		if (value == null || value.isBlank()) return null;
		String text = value.strip();
		if (!text.matches("(?i)[a-z][a-z0-9+.-]*://.*")) text = "https://" + text;
		if (text.length() > MAX_LENGTH) return null;
		try {
			URI uri = new URI(text);
			String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
			String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
			if (!scheme.equals("https") && !scheme.equals("http")) return null;
			if (uri.getUserInfo() != null || !host.matches("[a-z0-9-]+(?:\\.[a-z0-9-]+)+")) return null;
			if (site != null && !host.equals(site) && !host.endsWith("." + site)) return null;
			return text;
		}
		catch (URISyntaxException notAnAddress) {
			return null;
		}
	}
}
