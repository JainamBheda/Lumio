package com.lumio.auth.api;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings for links, browser origins, and token lifetimes. */
@ConfigurationProperties(prefix = "lumio.auth")
public record AuthProperties(
		String baseUrl,
		List<String> allowedOrigins,
		long verificationTokenMinutes,
		long passwordResetTokenMinutes) {
}
