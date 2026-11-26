package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.lumio.auth.api.GoogleOidcProperties;

/** Verifies environment-specific Google registration and signature validation setup. */
class GoogleOidcConfigTest {

	@Test
	void registersAuthorizationCodeClientWithOnlyRequiredScopes() {
		GoogleOidcConfig config = new GoogleOidcConfig();
		ClientRegistrationRepository repository = config.googleClientRegistrationRepository(
				GoogleOidcTestFixtures.properties());

		ClientRegistration registration = repository.findByRegistrationId("google");

		assertThat(registration).isNotNull();
		assertThat(registration.getScopes()).containsExactlyInAnyOrder("openid", "email", "profile");
		assertThat(registration.getScopes()).hasSize(3);
		assertThat(registration.getAuthorizationGrantType()).isEqualTo(AuthorizationGrantType.AUTHORIZATION_CODE);
		assertThat(registration.getClientAuthenticationMethod())
				.isEqualTo(ClientAuthenticationMethod.CLIENT_SECRET_BASIC);
		assertThat(registration.getRedirectUri()).isEqualTo(GoogleOidcTestFixtures.REDIRECT_URI);
		assertThat(registration.getProviderDetails().getIssuerUri()).isEqualTo(GoogleOidcTestFixtures.ISSUER);
		assertThat(registration.getProviderDetails().getJwkSetUri()).isNotBlank();
		assertThat(registration.getClientSettings().isRequireProofKey()).isTrue();
	}

	@Test
	void createsJwksBackedDecoderForGoogle() {
		GoogleOidcConfig config = new GoogleOidcConfig();
		ClientRegistration registration = config
				.googleClientRegistrationRepository(GoogleOidcTestFixtures.properties())
				.findByRegistrationId("google");

		assertThat(config.googleJwtDecoderFactory().createDecoder(registration))
				.isInstanceOf(NimbusJwtDecoder.class);
	}

	@Test
	void rejectsConfigurationForAnotherIssuer() {
		GoogleOidcProperties properties = new GoogleOidcProperties("https://evil.example",
				GoogleOidcTestFixtures.CLIENT_ID, GoogleOidcTestFixtures.CLIENT_SECRET,
				GoogleOidcTestFixtures.REDIRECT_URI, 10);

		assertThatThrownBy(() -> new GoogleOidcConfig().googleClientRegistrationRepository(properties))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void rejectsMissingRedirectUri() {
		GoogleOidcProperties properties = new GoogleOidcProperties(GoogleOidcTestFixtures.ISSUER,
				GoogleOidcTestFixtures.CLIENT_ID, GoogleOidcTestFixtures.CLIENT_SECRET, " ", 10);

		assertThatThrownBy(() -> new GoogleOidcConfig().googleClientRegistrationRepository(properties))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void rejectsMissingClientSecret() {
		GoogleOidcProperties properties = new GoogleOidcProperties(GoogleOidcTestFixtures.ISSUER,
				GoogleOidcTestFixtures.CLIENT_ID, " ", GoogleOidcTestFixtures.REDIRECT_URI, 10);

		assertThatThrownBy(() -> new GoogleOidcConfig().googleClientRegistrationRepository(properties))
				.isInstanceOf(IllegalStateException.class);
	}

}
