package com.lumio.auth.domain;

import java.util.Locale;

/** Pure rules for the canonical email address used as the login identifier. */
public final class EmailAddress {

	private EmailAddress() {
	}

	public static String normalize(String value) {
		return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
	}

	public static boolean isValid(String value) {
		String email = normalize(value);
		return email.length() <= 254
				&& email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
	}

}
