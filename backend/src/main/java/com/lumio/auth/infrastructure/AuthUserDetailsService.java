package com.lumio.auth.infrastructure;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.lumio.auth.domain.EmailAddress;

/** Loads password credentials without exposing whether an address exists. */
@Service
public final class AuthUserDetailsService implements UserDetailsService {

	private final UserAccountRepository userRepository;

	public AuthUserDetailsService(UserAccountRepository userRepository) {
		this.userRepository = userRepository;
	}

	@Override
	public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
		String email = EmailAddress.normalize(username);
		UserAccountEntity user = userRepository.findByEmail(email).orElseThrow(() -> userNotFound());
		if (user.passwordHash() == null || user.passwordHash().isBlank()) {
			throw userNotFound();
		}
		return User.withUsername(user.email())
				.password(user.passwordHash())
				.roles("USER")
				.build();
	}

	private static UsernameNotFoundException userNotFound() {
		return new UsernameNotFoundException("Invalid credentials");
	}

}
