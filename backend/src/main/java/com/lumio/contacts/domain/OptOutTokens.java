package com.lumio.contacts.domain;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Opt-out links that need no account: {@code o1.<address hash>.<signature>}. The token carries only the SHA-256 of
 * the address, never the address, and an HMAC-SHA256 signature so nobody can make one for another address. Tokens
 * don't expire: an unsubscribe link must keep working long after the email was sent.
 */
public final class OptOutTokens {

	private static final String PREFIX = "o1.";
	private static final Pattern SHAPE = Pattern.compile("o1\\.[A-Za-z0-9_-]{43}\\.[A-Za-z0-9_-]{43}");
	private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
	private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

	private final byte[] key;

	public OptOutTokens(byte[] key) {
		if (key == null || key.length < 32) throw new IllegalArgumentException("The opt-out key needs at least 32 bytes");
		this.key = key.clone();
	}

	/** A token for an address, given its {@link com.lumio.common.privacy.EmailHash} (64 hex characters). */
	public String issue(String emailHash) {
		byte[] hash = HexFormat.of().parseHex(emailHash);
		return PREFIX + ENCODER.encodeToString(hash) + "." + ENCODER.encodeToString(sign(emailHash));
	}

	/** The address hash a genuine token was issued for, or empty for anything else. */
	public Optional<String> verify(String token) {
		if (token == null || !SHAPE.matcher(token).matches()) return Optional.empty();
		String[] parts = token.split("\\.");
		byte[] hash = DECODER.decode(parts[1]);
		if (hash.length != 32) return Optional.empty();
		String emailHash = HexFormat.of().formatHex(hash);
		return MessageDigest.isEqual(sign(emailHash), DECODER.decode(parts[2])) ? Optional.of(emailHash) : Optional.empty();
	}

	private byte[] sign(String emailHash) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(key, "HmacSHA256"));
			return mac.doFinal(("lumio-opt-out:v1:" + emailHash).getBytes(StandardCharsets.UTF_8));
		}
		catch (GeneralSecurityException exception) {
			throw new IllegalStateException("HMAC-SHA256 is unavailable", exception);
		}
	}
}
