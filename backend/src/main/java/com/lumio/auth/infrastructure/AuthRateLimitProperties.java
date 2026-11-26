package com.lumio.auth.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Tunable per-client request budgets for sensitive auth endpoints. */
@ConfigurationProperties(prefix = "lumio.auth.rate-limit")
public record AuthRateLimitProperties(
		boolean enabled,
		int loginAttempts,
		int loginWindowMinutes,
		int requestAttempts,
		int requestWindowMinutes,
		int confirmationAttempts,
		int confirmationWindowMinutes) {
}
