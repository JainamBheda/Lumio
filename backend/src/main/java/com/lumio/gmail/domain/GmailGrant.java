package com.lumio.gmail.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import tools.jackson.databind.JsonNode;

/**
 * What Lumio asks Google for and what it accepts back. It asks for {@code gmail.send} and the two identity scopes that
 * name the address; it refuses a grant that lacks {@code gmail.send} or carries any scope beyond those (Google can
 * merge scopes granted to the same client earlier, so the granted list is checked, not assumed).
 */
public final class GmailGrant {

	public static final String SEND_SCOPE = "https://www.googleapis.com/auth/gmail.send";
	/** The exact scopes requested: identity (which address this is) and send. No Gmail read scope. */
	public static final String REQUESTED = "openid email " + SEND_SCOPE;

	/** Identity scopes Google may report for what was asked, or for an earlier sign-in with the same client. */
	private static final Set<String> IDENTITY = Set.of("openid", "email", "profile",
			"https://www.googleapis.com/auth/userinfo.email", "https://www.googleapis.com/auth/userinfo.profile");
	private static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");
	private static final SecureRandom RANDOM = new SecureRandom();

	private GmailGrant() {
	}

	public enum Verdict {
		OK, MISSING_SEND, EXTRA_SCOPES
	}

	/** Checks the space-separated {@code scope} of a token response. */
	public static Verdict check(String granted) {
		Set<String> scopes = scopes(granted);
		if (!scopes.contains(SEND_SCOPE)) {
			return scopes.stream().anyMatch(s -> !IDENTITY.contains(s)) ? Verdict.EXTRA_SCOPES : Verdict.MISSING_SEND;
		}
		return scopes.stream().allMatch(s -> s.equals(SEND_SCOPE) || IDENTITY.contains(s)) ? Verdict.OK : Verdict.EXTRA_SCOPES;
	}

	/** The granted scopes, deduplicated and sorted, as they are stored. */
	public static String normalized(String granted) {
		return String.join(" ", scopes(granted).stream().sorted().toList());
	}

	private static Set<String> scopes(String granted) {
		if (granted == null || granted.isBlank()) return Set.of();
		return new LinkedHashSet<>(Arrays.asList(granted.strip().split("\\s+")));
	}

	/**
	 * The verified address in an ID token's claims, or empty when the token is not for this client, not from Google,
	 * expired, or the address is not verified. The token came straight from Google's token endpoint over TLS, which
	 * OpenID Connect Core 3.1.3.7 accepts in place of checking its signature; the claims are still checked.
	 */
	public static Optional<String> address(JsonNode claims, String clientId, Instant now) {
		if (claims == null || !claims.isObject()) return Optional.empty();
		if (!ISSUERS.contains(claims.path("iss").asString(""))) return Optional.empty();
		JsonNode aud = claims.path("aud");
		boolean forUs = aud.isArray() ? containsText(aud, clientId) : clientId.equals(aud.asString(""));
		if (!forUs) return Optional.empty();
		if (!claims.path("exp").canConvertToLong() || claims.path("exp").asLong() <= now.getEpochSecond()) return Optional.empty();
		JsonNode verified = claims.path("email_verified");
		boolean isVerified = verified.isBoolean() ? verified.asBoolean() : "true".equals(verified.asString(""));
		String email = claims.path("email").asString("").strip().toLowerCase(Locale.ROOT);
		if (!isVerified || email.isEmpty() || email.length() > 254 || !email.contains("@")) return Optional.empty();
		return Optional.of(email);
	}

	private static boolean containsText(JsonNode array, String value) {
		for (JsonNode item : array) if (value.equals(item.asString(""))) return true;
		return false;
	}

	/** A random URL-safe value: the OAuth state and the PKCE verifier. */
	public static String random() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/** The PKCE S256 challenge for a verifier (RFC 7636). */
	public static String challenge(String verifier) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
