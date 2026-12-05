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

	/** False while the local placeholders from {@code application.yml} are still in place. */
	public boolean configured() {
		return !"local-google-client-id".equals(clientId) && !"local-google-client-secret".equals(clientSecret);
	}

}
