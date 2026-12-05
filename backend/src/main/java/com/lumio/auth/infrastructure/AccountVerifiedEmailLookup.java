package com.lumio.auth.infrastructure;

import org.springframework.stereotype.Component;

import com.lumio.auth.domain.EmailAddress;
import com.lumio.common.security.VerifiedEmailLookup;

/** Reads the proof recorded by Google sign-in or a completed password reset. */
@Component
public final class AccountVerifiedEmailLookup implements VerifiedEmailLookup {

	private final UserAccountRepository users;

	public AccountVerifiedEmailLookup(UserAccountRepository users) {
		this.users = users;
	}

	@Override
	public boolean isVerified(String email) {
		return users.findByEmail(EmailAddress.normalize(email))
				.map(user -> user.emailVerifiedAt() != null)
				.orElse(false);
	}

}
