package com.lumio.auth.domain;

/** Converts a raw token into the value stored in the database. */
public interface AuthTokenHasher {

	String hash(String rawToken);

}
