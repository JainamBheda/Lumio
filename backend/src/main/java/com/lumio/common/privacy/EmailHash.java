package com.lumio.common.privacy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * The SHA-256 of a trimmed, lower-cased email address, as 64 hex characters. Suppression and opt-out work on this
 * hash, so an address that opted out is never stored in clear. In SQL the same value is
 * {@code encode(sha256(convert_to(lower(btrim(email)), 'UTF8')), 'hex')}.
 */
public final class EmailHash {

	private EmailHash() {
	}

	public static String of(String email) {
		if (email == null || email.isBlank()) throw new IllegalArgumentException("An address is required");
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(email.strip().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}

	public static boolean valid(String hash) {
		return hash != null && hash.matches("[0-9a-f]{64}");
	}
}
