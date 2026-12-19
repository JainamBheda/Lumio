package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.lumio.auth.api.GoogleOidcProperties;
import com.lumio.auth.api.LinkedInOidcProperties;

/** Verifies the Google and LinkedIn registrations and signature validation setup. */
class OidcClientConfigTest {

	@Test
	void registersAuthorizationCodeClientWithOnlyRequiredScopes() {
		OidcClientConfig config = new OidcClientConfig();
		ClientRegistrationRepository repository = config.oidcClientRegistrationRepository(
				GoogleOidcTestFixtures.properties(), GoogleOidcTestFixtures.linkedInProperties());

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
		OidcClientConfig config = new OidcClientConfig();
		ClientRegistration registration = config
				.oidcClientRegistrationRepository(GoogleOidcTestFixtures.properties(), GoogleOidcTestFixtures.linkedInProperties())
				.findByRegistrationId("google");

		assertThat(config.oidcJwtDecoderFactory().createDecoder(registration))
				.isInstanceOf(NimbusJwtDecoder.class);
	}

	@Test
	void rejectsConfigurationForAnotherIssuer() {
		GoogleOidcProperties properties = new GoogleOidcProperties("https://evil.example",
				GoogleOidcTestFixtures.CLIENT_ID, GoogleOidcTestFixtures.CLIENT_SECRET,
				GoogleOidcTestFixtures.REDIRECT_URI, 10);

		assertThatThrownBy(() -> new OidcClientConfig().oidcClientRegistrationRepository(properties, GoogleOidcTestFixtures.linkedInProperties()))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void rejectsMissingRedirectUri() {
		GoogleOidcProperties properties = new GoogleOidcProperties(GoogleOidcTestFixtures.ISSUER,
				GoogleOidcTestFixtures.CLIENT_ID, GoogleOidcTestFixtures.CLIENT_SECRET, " ", 10);

		assertThatThrownBy(() -> new OidcClientConfig().oidcClientRegistrationRepository(properties, GoogleOidcTestFixtures.linkedInProperties()))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void rejectsMissingClientSecret() {
		GoogleOidcProperties properties = new GoogleOidcProperties(GoogleOidcTestFixtures.ISSUER,
				GoogleOidcTestFixtures.CLIENT_ID, " ", GoogleOidcTestFixtures.REDIRECT_URI, 10);

		assertThatThrownBy(() -> new OidcClientConfig().oidcClientRegistrationRepository(properties, GoogleOidcTestFixtures.linkedInProperties()))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void registersLinkedInForItsOwnVariantOfTheFlow() {
		ClientRegistration registration = GoogleOidcTestFixtures.linkedInRegistration();

		assertThat(registration.getScopes()).containsExactlyInAnyOrder("openid", "email");
		assertThat(registration.getAuthorizationGrantType()).isEqualTo(AuthorizationGrantType.AUTHORIZATION_CODE);
		assertThat(registration.getClientAuthenticationMethod())
				.isEqualTo(ClientAuthenticationMethod.CLIENT_SECRET_POST);
		assertThat(registration.getClientSettings().isRequireProofKey()).isFalse();
		assertThat(registration.getProviderDetails().getIssuerUri()).isEqualTo("https://www.linkedin.com/oauth");
		assertThat(new OidcClientConfig().oidcJwtDecoderFactory().createDecoder(registration))
				.isInstanceOf(NimbusJwtDecoder.class);
	}

	@Test
	void linkedInWithoutBothCredentialsIsLeftOut() {
		for (LinkedInOidcProperties incomplete : List.of(new LinkedInOidcProperties("", "", ""),
				new LinkedInOidcProperties("id", " ", "http://localhost:8080/login/oauth2/code/linkedin"),
				new LinkedInOidcProperties(null, "secret", "http://localhost:8080/login/oauth2/code/linkedin"))) {
			ClientRegistrationRepository repository = new OidcClientConfig()
					.oidcClientRegistrationRepository(GoogleOidcTestFixtures.properties(), incomplete);

			assertThat(repository.findByRegistrationId("linkedin")).isNull();
			assertThat(repository.findByRegistrationId("google")).isNotNull();
		}
	}

	@Test
	void linkedInCredentialsWithoutARedirectUriFailAtStartup() {
		assertThatThrownBy(() -> new OidcClientConfig().oidcClientRegistrationRepository(
				GoogleOidcTestFixtures.properties(), new LinkedInOidcProperties("id", "secret", "")))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("redirect-uri");
	}

	@Test
	void onlyLinkedInSignInStartsWithoutNonceAndPkce() {
		OidcClientConfig config = new OidcClientConfig();
		OAuth2AuthorizationRequestResolver resolver = config.oidcAuthorizationRequestResolver(
				config.oidcClientRegistrationRepository(GoogleOidcTestFixtures.properties(),
						GoogleOidcTestFixtures.linkedInProperties()));

		OAuth2AuthorizationRequest google = resolver.resolve(start("google"));
		OAuth2AuthorizationRequest linkedIn = resolver.resolve(start("linkedin"));

		assertThat(google.getAuthorizationRequestUri()).contains("nonce=", "code_challenge=", "state=");
		assertThat(google.<String>getAttribute("nonce")).isNotBlank();
		assertThat(linkedIn.getAuthorizationRequestUri()).startsWith("https://www.linkedin.com/oauth/v2/authorization?")
				.contains("state=").doesNotContain("nonce", "code_challenge");
		assertThat(linkedIn.getState()).isNotBlank();
		assertThat(linkedIn.<String>getAttribute("nonce")).isNull();
		assertThat(linkedIn.<String>getAttribute("code_verifier")).isNull();
	}

	private static MockHttpServletRequest start(String provider) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/oauth2/authorization/" + provider);
		request.setServletPath("/oauth2/authorization/" + provider);
		return request;
	}

}
