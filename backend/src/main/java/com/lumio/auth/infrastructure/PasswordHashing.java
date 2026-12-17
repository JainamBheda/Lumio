package com.lumio.auth.infrastructure;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * BCrypt at one cost. A hash stored at any other cost still verifies, and is made again at this cost the next
 * time its owner signs in: Spring Security asks {@link #upgradeEncoding} after a successful check and then
 * saves the new hash through {@link AuthUserDetailsService#updatePassword}.
 */
final class PasswordHashing extends BCryptPasswordEncoder {

	/** Each step doubles the work; 11 takes about a third of a second per check on a laptop. */
	static final int COST = 11;

	private static final Pattern BCRYPT = Pattern.compile("\\$2[abxy]?\\$(\\d{2})\\$[./A-Za-z0-9]{53}");

	PasswordHashing() {
		super(COST);
	}

	@Override
	protected boolean upgradeEncodingNonNull(String encoded) {
		Matcher hash = BCRYPT.matcher(encoded);
		return hash.matches() && Integer.parseInt(hash.group(1)) != COST;
	}

}
