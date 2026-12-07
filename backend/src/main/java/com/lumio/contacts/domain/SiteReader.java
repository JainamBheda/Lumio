package com.lumio.contacts.domain;

import java.net.URI;

/** Reads one public web page under the crawler's rules: robots.txt, public addresses only, polite spacing. */
public interface SiteReader {

	Page read(URI uri);

	/** The page as served, or {@code error} (such as {@code ROBOTS_DISALLOWED} or {@code HTTP_404}) and no HTML. */
	record Page(URI uri, String html, String error) {

		public static Page failed(URI uri, String error) {
			return new Page(uri, null, error == null ? "FAILED" : error);
		}

		public boolean ok() {
			return error == null && html != null;
		}

		public boolean blocked() {
			return "ROBOTS_DISALLOWED".equals(error) || "UNSAFE_ADDRESS".equals(error);
		}
	}
}
