package com.lumio.auth.domain;

/** Creates a high-entropy raw token. The raw value is never persisted. */
public interface AuthTokenGenerator {

	String generate();

}
