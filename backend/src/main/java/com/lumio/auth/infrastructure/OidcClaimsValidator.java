package com.lumio.auth.infrastructure;

import java.net.URL;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import com.lumio.auth.domain.EmailAddress;
import com.lumio.auth.domain.OidcProvider;

/** Defense-in-depth checks on a provider's mocked or real OIDC response claims. */
@Component
public final class OidcClaimsValidator {

	private static final OAuth2Error INVALID_RESPONSE = new OAuth2Error("invalid_oidc_response",
			"The OpenID Connect response was invalid.", null);

	private final Clock clock;

	public OidcClaimsValidator(Clock clock) {
		this.clock = clock;
	}

	public void validate(OidcUser user, ClientRegistration registration) {
		if (user == null || registration == null) {
			throw invalid();
		}
		OidcProvider provider = OidcProvider.fromId(registration.getRegistrationId())
				.orElseThrow(OidcClaimsValidator::invalid);

		URL issuer = user.getIdToken().getIssuer();
		if (issuer == null
				|| !Objects.equals(registration.getProviderDetails().getIssuerUri(), issuer.toExternalForm())) {
			throw invalid();
		}

		List<String> audience = user.getIdToken().getAudience();
		if (audience == null || !audience.contains(registration.getClientId())) {
			throw invalid();
		}

		Instant expiresAt = user.getIdToken().getExpiresAt();
		if (expiresAt == null || !expiresAt.isAfter(clock.instant())) {
			throw invalid();
		}

		// Spring Security compares this hash with the nonce stored in the
		// authorization request. Requiring a value here prevents an unsigned or
		// partially constructed response from reaching the account layer. LinkedIn
		// never returns a nonce, so none is sent; its sign-in relies on the state.
		String nonce = user.getIdToken().getNonce();
		if (provider != OidcProvider.LINKEDIN && (nonce == null || nonce.isBlank())) {
			throw invalid();
		}

		String subject = user.getSubject();
		if (subject == null || subject.isBlank() || subject.length() > 255) {
			throw invalid();
		}
		if (!EmailAddress.isValid(user.getEmail()) || !Boolean.TRUE.equals(user.getEmailVerified())) {
			throw invalid();
		}
	}

	static OAuth2AuthenticationException invalid() {
		return new OAuth2AuthenticationException(INVALID_RESPONSE, INVALID_RESPONSE.getDescription());
	}

}
