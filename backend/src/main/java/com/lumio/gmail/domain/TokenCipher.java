package com.lumio.gmail.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Seals OAuth tokens with AES-256-GCM before they are stored. A sealed value is {@code gt1.<key id>.<nonce and
 * ciphertext>}; the key id is derived from the key, so old keys keep opening what they sealed while new values use the
 * current key. The context (account and token kind) is bound in as associated data, so a sealed token copied to
 * another row or another column does not open.
 */
public final class TokenCipher {

	private static final String PREFIX = "gt1.";
	private static final int NONCE_BYTES = 12;
	private static final int TAG_BITS = 128;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final String currentId;
	private final Map<String, SecretKeySpec> keys = new LinkedHashMap<>();

	/** @param current a 32-byte key; {@code old} are keys that only open values sealed earlier */
	public TokenCipher(byte[] current, List<byte[]> old) {
		currentId = add(current);
		for (byte[] key : old) add(key);
	}

	public String currentKeyId() {
		return currentId;
	}

	public String seal(String plain, String context) {
		try {
			byte[] nonce = new byte[NONCE_BYTES];
			RANDOM.nextBytes(nonce);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, keys.get(currentId), new GCMParameterSpec(TAG_BITS, nonce));
			cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
			byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
			byte[] out = ByteBuffer.allocate(nonce.length + sealed.length).put(nonce).put(sealed).array();
			return PREFIX + currentId + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(out);
		}
		catch (GeneralSecurityException exception) {
			throw new IllegalStateException("Token sealing failed", exception);
		}
	}

	/** @throws IllegalArgumentException when the value is malformed, the key is unknown or the value was altered */
	public String open(String sealed, String context) {
		String[] parts = sealed == null ? new String[0] : sealed.split("\\.", -1);
		if (parts.length != 3 || !(parts[0] + ".").equals(PREFIX) || !keys.containsKey(parts[1])) {
			throw new IllegalArgumentException("Not a token this key ring can open");
		}
		try {
			byte[] in = Base64.getUrlDecoder().decode(parts[2]);
			if (in.length <= NONCE_BYTES) throw new IllegalArgumentException("Sealed token too short");
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, keys.get(parts[1]), new GCMParameterSpec(TAG_BITS, in, 0, NONCE_BYTES));
			cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
			return new String(cipher.doFinal(in, NONCE_BYTES, in.length - NONCE_BYTES), StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException | IllegalArgumentException exception) {
			throw new IllegalArgumentException("Token could not be opened");
		}
	}

	/** Whether the value was sealed with the current key. */
	public boolean current(String sealed) {
		return sealed != null && sealed.startsWith(PREFIX + currentId + ".");
	}

	/** A short public name for a key: the start of its SHA-256, never the key itself. */
	public static String keyId(byte[] key) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(key);
			return HexFormat.of().formatHex(digest, 0, 6);
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException(exception);
		}
	}

	/** Reads a key written as base64 (standard or URL-safe); it must be 32 bytes. */
	public static byte[] parseKey(String text) {
		String clean = text == null ? "" : text.strip();
		byte[] key;
		try {
			key = clean.contains("-") || clean.contains("_") ? Base64.getUrlDecoder().decode(clean) : Base64.getDecoder().decode(clean);
		}
		catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("A token key must be base64");
		}
		if (key.length != 32) throw new IllegalArgumentException("A token key must be 32 bytes (44 base64 characters)");
		return key;
	}

	private String add(byte[] key) {
		if (key == null || key.length != 32) throw new IllegalArgumentException("A token key must be 32 bytes");
		String id = keyId(key);
		keys.putIfAbsent(id, new SecretKeySpec(key.clone(), "AES"));
		return id;
	}
}
