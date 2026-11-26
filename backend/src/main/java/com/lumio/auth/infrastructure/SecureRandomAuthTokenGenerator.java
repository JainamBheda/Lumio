package com.lumio.auth.infrastructure;

import java.security.SecureRandom;
import java.util.Base64;

import org.springframework.stereotype.Component;

import com.lumio.auth.domain.AuthTokenGenerator;

/** Generates URL-safe, 256-bit tokens. Raw values exist only in memory. */
@Component
public final class SecureRandomAuthTokenGenerator implements AuthTokenGenerator {

	private static final int BYTE_LENGTH = 32;

	private final SecureRandom random = new SecureRandom();

	@Override
	public String generate() {
		byte[] bytes = new byte[BYTE_LENGTH];
		random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

}
