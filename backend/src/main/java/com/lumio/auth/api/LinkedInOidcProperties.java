package com.lumio.auth.api;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/** Environment-specific settings for "Sign In with LinkedIn using OpenID Connect". */
@ConfigurationProperties(prefix = "lumio.auth.linkedin")
public record LinkedInOidcProperties(String clientId, String clientSecret, String redirectUri) {

	/** LinkedIn sign-in is optional: without both credentials it stays off and the app still starts. */
	public boolean configured() {
		return StringUtils.hasText(clientId) && StringUtils.hasText(clientSecret);
	}

}
