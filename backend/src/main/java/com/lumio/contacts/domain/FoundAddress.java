package com.lumio.contacts.domain;

/**
 * An address read from a posting or a page, with what the text around it says. {@code name} is kept only when it
 * sits right next to the address and the address contains part of it. {@code evidence} is the sentence it came
 * from, at most 300 characters.
 */
public record FoundAddress(String email, String name, String role, ContactType type, String evidence, String sourceUrl,
		How how) {

	/** How the address appeared on the page. */
	public enum How {
		TEXT, MAILTO, STRUCTURED_DATA, SPELLED_OUT
	}

	public FoundAddress {
		if (email == null || email.isBlank()) throw new IllegalArgumentException("An address is required");
		if (type == null) throw new IllegalArgumentException("A type is required");
		evidence = evidence == null ? null : evidence.length() > 300 ? evidence.substring(0, 297) + "..." : evidence;
	}

	public String domain() {
		return email.substring(email.indexOf('@') + 1);
	}

	public boolean named() {
		return name != null;
	}
}
