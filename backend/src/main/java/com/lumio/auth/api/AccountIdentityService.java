package com.lumio.auth.api;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Public auth-module boundary for resolving an authenticated account identity. */
@Service
public class AccountIdentityService {
	private final UserAccountRepository users;

	public AccountIdentityService(UserAccountRepository users) { this.users = users; }

	public UUID requireUserId(String authenticatedEmail) {
		if (authenticatedEmail == null) {
			throw new ApiException(401, ErrorCodes.UNAUTHORIZED, "Unauthorized", "Authentication is required.");
		}
		return users.findByEmail(authenticatedEmail).map(user -> user.id())
				.orElseThrow(() -> new ApiException(401, ErrorCodes.UNAUTHORIZED,
						"Unauthorized", "Authentication is required."));
	}
}
