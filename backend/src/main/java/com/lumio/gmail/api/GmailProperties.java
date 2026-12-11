package com.lumio.gmail.api;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Sending from the candidate's Gmail. The OAuth client is the one used for Google sign-in ({@code lumio.auth.google});
 * its redirect URIs must include {@code redirectUri}. Google's endpoints are settings only so tests can point them at a
 * local stub.
 *
 * @param enabled switch, off by default
 * @param redirectUri where Google returns the candidate after consent: this backend's {@code /api/v1/gmail/callback}
 * @param tokenEncryptionKey base64 of 32 random bytes that seal stored tokens; required when enabled
 * @param oldTokenEncryptionKeys comma-separated keys used before, kept until no stored token needs them
 */
@ConfigurationProperties(prefix = "lumio.gmail")
public record GmailProperties(
		boolean enabled,
		String redirectUri,
		String authorizationUri,
		String tokenUri,
		String revokeUri,
		String sendUri,
		String tokenEncryptionKey,
		String oldTokenEncryptionKeys) {

	public GmailProperties {
		redirectUri = or(redirectUri, "http://localhost:8080/api/v1/gmail/callback");
		authorizationUri = or(authorizationUri, "https://accounts.google.com/o/oauth2/v2/auth");
		tokenUri = or(tokenUri, "https://oauth2.googleapis.com/token");
		revokeUri = or(revokeUri, "https://oauth2.googleapis.com/revoke");
		sendUri = or(sendUri, "https://gmail.googleapis.com/gmail/v1/users/me/messages/send");
		tokenEncryptionKey = tokenEncryptionKey == null ? "" : tokenEncryptionKey.strip();
		oldTokenEncryptionKeys = oldTokenEncryptionKeys == null ? "" : oldTokenEncryptionKeys.strip();
	}

	private static String or(String value, String fallback) {
		return value == null || value.isBlank() ? fallback : value.strip();
	}
}
