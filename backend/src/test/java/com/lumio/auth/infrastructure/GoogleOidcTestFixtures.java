package com.lumio.auth.infrastructure;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistration.ClientSettings;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import com.lumio.auth.api.GoogleOidcProperties;
import com.lumio.auth.api.LinkedInOidcProperties;

/** Shared OIDC claims and client registration for mocked provider responses. */
final class GoogleOidcTestFixtures {

	static final String CLIENT_ID = "test-client-id";
	static final String CLIENT_SECRET = "test-client-secret";
	static final String ISSUER = "https://accounts.google.com";
	static final String REDIRECT_URI = "http://localhost:8080/login/oauth2/code/google";
	static final String SUBJECT = "google-subject-123";
	static final String LINKEDIN_SUBJECT = "linkedin-subject-456";
	static final String EMAIL = "person@example.com";
	static final String NONCE = "test-nonce-value";
	static final Instant NOW = Instant.parse("2026-11-26T00:00:00Z");

	private GoogleOidcTestFixtures() {
	}

	static GoogleOidcProperties properties() {
		return new GoogleOidcProperties(ISSUER, CLIENT_ID, CLIENT_SECRET, REDIRECT_URI, 10);
	}

	static ClientRegistration registration() {
		return ClientRegistration.withRegistrationId("google")
				.clientId(CLIENT_ID)
				.clientSecret(CLIENT_SECRET)
				.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.redirectUri(REDIRECT_URI)
				.scope("openid", "email", "profile")
				.authorizationUri(ISSUER + "/o/oauth2/v2/auth")
				.tokenUri("https://oauth2.googleapis.com/token")
				.jwkSetUri("https://www.googleapis.com/oauth2/v3/certs")
				.userInfoUri("https://openidconnect.googleapis.com/v1/userinfo")
				.userNameAttributeName("sub")
				.issuerUri(ISSUER)
				.clientName("Google")
				.clientSettings(ClientSettings.builder().requireProofKey(true).build())
				.build();
	}

	static OidcIdToken idToken() {
		return idToken(ISSUER, CLIENT_ID, NOW.plusSeconds(3600), nonceHash(NONCE), EMAIL, true);
	}

	static OidcIdToken idToken(String issuer, String audience, Instant expiresAt, String nonce,
			String email, boolean emailVerified) {
		Map<String, Object> claims = new HashMap<>();
		claims.put("iss", issuer);
		claims.put("aud", audience);
		claims.put("sub", SUBJECT);
		claims.put("nonce", nonce);
		claims.put("email", email);
		claims.put("email_verified", emailVerified);
		Instant issuedAt = expiresAt.minusSeconds(60);
		claims.put("iat", java.util.Date.from(issuedAt));
		claims.put("exp", java.util.Date.from(expiresAt));
		return new OidcIdToken("test-id-token", issuedAt, expiresAt, claims);
	}

	/** A Google Workspace identity: {@code hd} marks Google as running the mailbox. */
	static OidcUser workspaceUser() {
		Map<String, Object> claims = new HashMap<>(idToken().getClaims());
		claims.put("hd", "example.com");
		return oidcUser(new OidcIdToken("test-id-token", NOW, NOW.plusSeconds(3600), claims));
	}

	static OidcUser oidcUser(OidcIdToken idToken) {
		return new DefaultOidcUser(List.of(), idToken);
	}

	static LinkedInOidcProperties linkedInProperties() {
		return new LinkedInOidcProperties("linkedin-client-id", "linkedin-client-secret",
				"http://localhost:8080/login/oauth2/code/linkedin");
	}

	/** The registration the app builds for LinkedIn. */
	static ClientRegistration linkedInRegistration() {
		return new OidcClientConfig().oidcClientRegistrationRepository(properties(), linkedInProperties())
				.findByRegistrationId("linkedin");
	}

	/** A LinkedIn identity: no nonce, and {@code email_verified} as LinkedIn's ID token sends it, a string. */
	static OidcUser linkedInUser(Object emailVerified) {
		Map<String, Object> claims = new HashMap<>();
		claims.put("iss", "https://www.linkedin.com/oauth");
		claims.put("aud", List.of("linkedin-client-id"));
		claims.put("sub", LINKEDIN_SUBJECT);
		claims.put("email", EMAIL);
		if (emailVerified != null) {
			claims.put("email_verified", emailVerified);
		}
		return oidcUser(new OidcIdToken("test-id-token", NOW, NOW.plusSeconds(3600), claims));
	}

	static String nonceHash(String nonce) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(nonce.getBytes(StandardCharsets.US_ASCII));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException(exception);
		}
	}

}
