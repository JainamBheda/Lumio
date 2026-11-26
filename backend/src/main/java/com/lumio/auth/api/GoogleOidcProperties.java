package com.lumio.auth.api;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Environment-specific settings for Google OpenID Connect sign-in. */
@ConfigurationProperties(prefix = "lumio.auth.google")
public record GoogleOidcProperties(
		String issuer,
		String clientId,
		String clientSecret,
		String redirectUri,
		long linkTokenMinutes) {
}
