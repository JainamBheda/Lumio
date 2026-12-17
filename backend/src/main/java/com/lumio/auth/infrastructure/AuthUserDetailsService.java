package com.lumio.auth.infrastructure;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.lumio.auth.domain.EmailAddress;

/**
 * Loads password credentials without exposing whether an address exists, and saves a hash remade at the
 * current cost after a successful sign-in ({@link PasswordHashing}).
 */
@Service
public final class AuthUserDetailsService implements UserDetailsService, UserDetailsPasswordService {

	private final UserAccountRepository userRepository;

	public AuthUserDetailsService(UserAccountRepository userRepository) {
		this.userRepository = userRepository;
	}

	@Override
	public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
		String email = EmailAddress.normalize(username);
		UserAccountEntity user = userRepository.findByEmail(email).orElseThrow(() -> userNotFound());
		// OIDC-only accounts have no password. An empty stored hash can never match a
		// submitted password, while still allowing a session for the linked identity.
		String passwordHash = user.passwordHash() == null ? "" : user.passwordHash();
		return User.withUsername(user.email())
				.password(passwordHash)
				.roles("USER")
				.build();
	}

	@Override
	public UserDetails updatePassword(UserDetails user, String newPassword) {
		// Only the hash just checked is replaced, so a password changed in the meantime is kept.
		userRepository.replacePasswordHash(user.getUsername(), user.getPassword(), newPassword);
		return User.withUserDetails(user).password(newPassword).build();
	}

	private static UsernameNotFoundException userNotFound() {
		return new UsernameNotFoundException("Invalid credentials");
	}

}
