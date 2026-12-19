package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

/** Verifies the defense-in-depth claim checks applied after provider validation. */
class OidcClaimsValidatorTest {

	private final OidcClaimsValidator validator = new OidcClaimsValidator(
			Clock.fixed(GoogleOidcTestFixtures.NOW, ZoneOffset.UTC));

	@Test
	void acceptsValidGoogleClaims() {
		assertThatCode(() -> validator.validate(
				GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()),
				GoogleOidcTestFixtures.registration()))
				.doesNotThrowAnyException();
	}

	@Test
	void rejectsUnexpectedIssuer() {
		assertRejected(GoogleOidcTestFixtures.idToken(
				"https://evil.example", GoogleOidcTestFixtures.CLIENT_ID,
				GoogleOidcTestFixtures.NOW.plusSeconds(3600),
				GoogleOidcTestFixtures.nonceHash(GoogleOidcTestFixtures.NONCE),
				GoogleOidcTestFixtures.EMAIL, true));
	}

	@Test
	void rejectsWrongAudience() {
		assertRejected(GoogleOidcTestFixtures.idToken(
				GoogleOidcTestFixtures.ISSUER, "another-client",
				GoogleOidcTestFixtures.NOW.plusSeconds(3600),
				GoogleOidcTestFixtures.nonceHash(GoogleOidcTestFixtures.NONCE),
				GoogleOidcTestFixtures.EMAIL, true));
	}

	@Test
	void rejectsExpiredToken() {
		assertRejected(GoogleOidcTestFixtures.idToken(
				GoogleOidcTestFixtures.ISSUER, GoogleOidcTestFixtures.CLIENT_ID,
				GoogleOidcTestFixtures.NOW.minusSeconds(1),
				GoogleOidcTestFixtures.nonceHash(GoogleOidcTestFixtures.NONCE),
				GoogleOidcTestFixtures.EMAIL, true));
	}

	@Test
	void rejectsMissingNonce() {
		assertRejected(GoogleOidcTestFixtures.idToken(
				GoogleOidcTestFixtures.ISSUER, GoogleOidcTestFixtures.CLIENT_ID,
				GoogleOidcTestFixtures.NOW.plusSeconds(3600), "",
				GoogleOidcTestFixtures.EMAIL, true));
	}

	@Test
	void rejectsUnverifiedEmail() {
		assertRejected(GoogleOidcTestFixtures.idToken(
				GoogleOidcTestFixtures.ISSUER, GoogleOidcTestFixtures.CLIENT_ID,
				GoogleOidcTestFixtures.NOW.plusSeconds(3600),
				GoogleOidcTestFixtures.nonceHash(GoogleOidcTestFixtures.NONCE),
				GoogleOidcTestFixtures.EMAIL, false));
	}

	private void assertRejected(org.springframework.security.oauth2.core.oidc.OidcIdToken idToken) {
		assertThatThrownBy(() -> validator.validate(
				GoogleOidcTestFixtures.oidcUser(idToken), GoogleOidcTestFixtures.registration()))
				.isInstanceOf(OAuth2AuthenticationException.class)
				.satisfies(exception -> org.assertj.core.api.Assertions.assertThat(
						((OAuth2AuthenticationException) exception).getError().getErrorCode())
						.isEqualTo("invalid_oidc_response"));
	}

	@Test
	void acceptsLinkedInClaimsWithoutANonceAndWithATextVerifiedFlag() {
		for (Object verified : new Object[] {"true", true}) {
			assertThatCode(() -> validator.validate(GoogleOidcTestFixtures.linkedInUser(verified),
					GoogleOidcTestFixtures.linkedInRegistration())).doesNotThrowAnyException();
		}
	}

	@Test
	void rejectsLinkedInWhenTheEmailIsNotVerified() {
		for (Object verified : new Object[] {"false", false, null}) {
			assertThatThrownBy(() -> validator.validate(GoogleOidcTestFixtures.linkedInUser(verified),
					GoogleOidcTestFixtures.linkedInRegistration()))
					.isInstanceOf(OAuth2AuthenticationException.class);
		}
	}

	@Test
	void rejectsOneProvidersTokenForTheOther() {
		assertThatThrownBy(() -> validator.validate(
				GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()),
				GoogleOidcTestFixtures.linkedInRegistration())).isInstanceOf(OAuth2AuthenticationException.class);
		assertThatThrownBy(() -> validator.validate(GoogleOidcTestFixtures.linkedInUser("true"),
				GoogleOidcTestFixtures.registration())).isInstanceOf(OAuth2AuthenticationException.class);
	}

}
