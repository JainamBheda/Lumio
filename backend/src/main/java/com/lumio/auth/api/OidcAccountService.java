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
import com.lumio.auth.domain.OidcProvider;
import com.lumio.auth.infrastructure.AuthUserDetailsService;
import com.lumio.auth.infrastructure.ExternalIdentityEntity;
import com.lumio.auth.infrastructure.ExternalIdentityRepository;
import com.lumio.auth.infrastructure.OidcClaimsValidator;
import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Maps a verified Google or LinkedIn identity to a local account. */
@Service
public class OidcAccountService {

	private final OidcClaimsValidator claimsValidator;
	private final ExternalIdentityRepository identityRepository;
	private final UserAccountRepository userRepository;
	private final AuthUserDetailsService userDetailsService;
	private final Clock clock;
	private final AuthSessionService sessions;

	public OidcAccountService(OidcClaimsValidator claimsValidator,
			ExternalIdentityRepository identityRepository, UserAccountRepository userRepository,
			AuthUserDetailsService userDetailsService, Clock clock, AuthSessionService sessions) {
		this.sessions = sessions;
		this.claimsValidator = claimsValidator;
		this.identityRepository = identityRepository;
		this.userRepository = userRepository;
		this.userDetailsService = userDetailsService;
		this.clock = clock;
	}

	/**
	 * Signs up or signs in with a provider. A known subject signs in directly, an
	 * unregistered email gets a new account, and a registered email is linked to
	 * its account when the provider is authoritative for the address.
	 */
	@Transactional
	public UserDetails signIn(OidcUser user, ClientRegistration registration) {
		claimsValidator.validate(user, registration);
		OidcProvider provider = provider(registration);
		String subject = user.getSubject();
		String email = EmailAddress.normalize(user.getEmail());

		Optional<ExternalIdentityEntity> linked = identityRepository
				.findByProviderAndSubject(provider.id(), subject);
		if (linked.isPresent()) {
			return principal(linked.get().userId());
		}
		Optional<UserAccountEntity> registered = userRepository.findByEmail(email);
		if (registered.isPresent()) {
			attach(registered.get(), user, provider);
			return principal(registered.get().id());
		}

		try {
			UserAccountEntity created = createAccount(email, subject, provider);
			return principal(created.id());
		}
		catch (DataIntegrityViolationException exception) {
			// A concurrent request may have linked the subject or registered the
			// email. Never log the values.
			return identityRepository
					.findByProviderAndSubject(provider.id(), subject)
					.map(identity -> principal(identity.userId()))
					.orElseThrow(() -> linkRequired(provider));
		}
	}

	/** Binds a provider's subject to the account that explicitly requested the link. */
	@Transactional
	public UserDetails linkAndSignIn(UUID userId, OidcUser user, ClientRegistration registration) {
		claimsValidator.validate(user, registration);
		OidcProvider provider = provider(registration);
		UserAccountEntity account = userRepository.findById(userId).orElseThrow(OidcAccountService::invalidOidc);
		if (!account.email().equals(EmailAddress.normalize(user.getEmail()))) {
			throw invalidOidc();
		}

		String subject = user.getSubject();
		Optional<ExternalIdentityEntity> existing = identityRepository
				.findByProviderAndSubject(provider.id(), subject);
		if (existing.isPresent() && !existing.get().userId().equals(userId)) {
			throw invalidOidc();
		}
		if (existing.isEmpty()) {
			identityRepository.saveAndFlush(new ExternalIdentityEntity(UUID.randomUUID(), userId,
					provider.id(), subject));
		}
		if (account.emailVerifiedAt() == null && provesAddress(provider)) {
			account.setEmailVerifiedAt(clock.instant());
			userRepository.saveAndFlush(account);
		}
		return principal(userId);
	}

	/**
	 * Links the provider to the account that already uses this email. Registration
	 * does not verify addresses, so an unproven password may have been set by
	 * someone else: it is removed and that account's sessions end. The owner can set
	 * a new one with "Forgot password". An address already proven keeps its password.
	 */
	private void attach(UserAccountEntity account, OidcUser user, OidcProvider provider) {
		boolean otherIdentityLinked = identityRepository.findByUserId(account.id()).stream()
				.anyMatch(identity -> provider.id().equals(identity.provider()));
		if (otherIdentityLinked || !authoritativeFor(user, provider)) {
			throw linkRequired(provider);
		}
		identityRepository.saveAndFlush(new ExternalIdentityEntity(UUID.randomUUID(), account.id(),
				provider.id(), user.getSubject()));
		if (account.emailVerifiedAt() == null) {
			account.setPasswordHash(null);
			account.setEmailVerifiedAt(clock.instant());
			userRepository.saveAndFlush(account);
			sessions.revokeAll(account.email());
		}
	}

	/**
	 * Google runs the mailbox for Gmail and Workspace ({@code hd}) addresses. For
	 * other addresses it only checked ownership once, as LinkedIn does for every
	 * address, so those need the password.
	 */
	private static boolean authoritativeFor(OidcUser user, OidcProvider provider) {
		return provider == OidcProvider.GOOGLE
				&& (EmailAddress.normalize(user.getEmail()).endsWith("@gmail.com")
						|| user.getClaimAsString("hd") != null);
	}

	/**
	 * Whether signing in records the address as proven, which admin access requires.
	 * LinkedIn runs no mailboxes and says its sign-in does not verify identity, so a
	 * LinkedIn account proves its address with a password reset or Google instead.
	 */
	private static boolean provesAddress(OidcProvider provider) {
		return provider == OidcProvider.GOOGLE;
	}

	private UserAccountEntity createAccount(String email, String subject, OidcProvider provider) {
		UserAccountEntity created = new UserAccountEntity(UUID.randomUUID(), email, null, clock.instant());
		if (provesAddress(provider)) {
			created.setEmailVerifiedAt(clock.instant());
		}
		userRepository.saveAndFlush(created);
		identityRepository.saveAndFlush(new ExternalIdentityEntity(UUID.randomUUID(), created.id(),
				provider.id(), subject));
		return created;
	}

	private static OidcProvider provider(ClientRegistration registration) {
		return OidcProvider.fromId(registration.getRegistrationId()).orElseThrow(OidcAccountService::invalidOidc);
	}

	private UserDetails principal(UUID userId) {
		UserAccountEntity account = userRepository.findById(userId).orElseThrow(OidcAccountService::invalidOidc);
		return userDetailsService.loadUserByUsername(account.email());
	}

	private static ApiException linkRequired(OidcProvider provider) {
		return new ApiException(409, ErrorCodes.ACCOUNT_LINK_REQUIRED, "Link required",
				"Sign in with your password, then link " + provider.displayName() + " from Settings.");
	}

	private static ApiException invalidOidc() {
		return new ApiException(401, ErrorCodes.UNAUTHORIZED, "Unauthorized",
				"Sign-in could not be completed.");
	}

}
