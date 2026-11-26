package com.lumio.auth.api;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.domain.EmailAddress;
import com.lumio.auth.infrastructure.AuthUserDetailsService;
import com.lumio.auth.infrastructure.ExternalIdentityEntity;
import com.lumio.auth.infrastructure.ExternalIdentityRepository;
import com.lumio.auth.infrastructure.GoogleOidcClaimsValidator;
import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Maps a verified Google identity to a local account without merging by email. */
@Service
public final class GoogleOidcAccountService {

	private final GoogleOidcClaimsValidator claimsValidator;
	private final ExternalIdentityRepository identityRepository;
	private final UserAccountRepository userRepository;
	private final AuthUserDetailsService userDetailsService;
	private final Clock clock;

	public GoogleOidcAccountService(GoogleOidcClaimsValidator claimsValidator,
			ExternalIdentityRepository identityRepository, UserAccountRepository userRepository,
			AuthUserDetailsService userDetailsService, Clock clock) {
		this.claimsValidator = claimsValidator;
		this.identityRepository = identityRepository;
		this.userRepository = userRepository;
		this.userDetailsService = userDetailsService;
		this.clock = clock;
	}

	/**
	 * Resolves a Google subject to an existing identity or creates a new account
	 * only when the verified email is not already registered. An existing email
	 * always requires explicit linking instead of an implicit merge.
	 */
	@Transactional
	public UserDetails signIn(OidcUser user, ClientRegistration registration) {
		claimsValidator.validate(user, registration);
		String subject = user.getSubject();
		String email = EmailAddress.normalize(user.getEmail());

		Optional<ExternalIdentityEntity> linked = identityRepository
				.findByProviderAndSubject(GoogleOidcClaimsValidator.PROVIDER, subject);
		if (linked.isPresent()) {
			return principal(linked.get().userId());
		}
		if (userRepository.findByEmail(email).isPresent()) {
			throw linkRequired();
		}

		try {
			UserAccountEntity created = createAccount(email, subject);
			return principal(created.id());
		}
		catch (DataIntegrityViolationException exception) {
			// A concurrent request may have linked the subject or registered the
			// email. Never log the values or merge into the email match.
			return identityRepository
					.findByProviderAndSubject(GoogleOidcClaimsValidator.PROVIDER, subject)
					.map(identity -> principal(identity.userId()))
					.orElseThrow(GoogleOidcAccountService::linkRequired);
		}
	}

	/** Binds a Google subject to the account that explicitly requested the link. */
	@Transactional
	public UserDetails linkAndSignIn(UUID userId, OidcUser user, ClientRegistration registration) {
		claimsValidator.validate(user, registration);
		UserAccountEntity account = userRepository.findById(userId).orElseThrow(GoogleOidcAccountService::invalidOidc);
		if (!account.email().equals(EmailAddress.normalize(user.getEmail()))) {
			throw invalidOidc();
		}

		String subject = user.getSubject();
		Optional<ExternalIdentityEntity> existing = identityRepository
				.findByProviderAndSubject(GoogleOidcClaimsValidator.PROVIDER, subject);
		if (existing.isPresent() && !existing.get().userId().equals(userId)) {
			throw invalidOidc();
		}
		if (existing.isEmpty()) {
			identityRepository.saveAndFlush(new ExternalIdentityEntity(UUID.randomUUID(), userId,
					GoogleOidcClaimsValidator.PROVIDER, subject));
		}
		if (account.emailVerifiedAt() == null) {
			account.setEmailVerifiedAt(clock.instant());
			userRepository.saveAndFlush(account);
		}
		return principal(userId);
	}

	private UserAccountEntity createAccount(String email, String subject) {
		UserAccountEntity created = new UserAccountEntity(UUID.randomUUID(), email, null, clock.instant());
		created.setEmailVerifiedAt(clock.instant());
		userRepository.saveAndFlush(created);
		identityRepository.saveAndFlush(new ExternalIdentityEntity(UUID.randomUUID(), created.id(),
				GoogleOidcClaimsValidator.PROVIDER, subject));
		return created;
	}

	private UserDetails principal(UUID userId) {
		UserAccountEntity account = userRepository.findById(userId).orElseThrow(GoogleOidcAccountService::invalidOidc);
		return userDetailsService.loadUserByUsername(account.email());
	}

	private static ApiException linkRequired() {
		return new ApiException(409, ErrorCodes.ACCOUNT_LINK_REQUIRED, "Link required",
				"Sign in with your password, then link Google from Settings.");
	}

	private static ApiException invalidOidc() {
		return new ApiException(401, ErrorCodes.UNAUTHORIZED, "Unauthorized",
				"Google sign-in could not be completed.");
	}

}
