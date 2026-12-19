package com.lumio.auth.domain;

import java.util.Arrays;
import java.util.Optional;

/** An identity provider candidates can sign in with. */
public enum OidcProvider {

	GOOGLE("google", "Google"),
	LINKEDIN("linkedin", "LinkedIn");

	private final String id;
	private final String displayName;

	OidcProvider(String id, String displayName) {
		this.id = id;
		this.displayName = displayName;
	}

	/** The registration ID in sign-in URLs, and the value stored with identities and link requests. */
	public String id() {
		return id;
	}

	public String displayName() {
		return displayName;
	}

	public static Optional<OidcProvider> fromId(String id) {
		return Arrays.stream(values()).filter(provider -> provider.id.equals(id)).findFirst();
	}

}
