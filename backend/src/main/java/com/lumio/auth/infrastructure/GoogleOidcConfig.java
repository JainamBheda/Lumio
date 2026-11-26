package com.lumio.auth.infrastructure;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.util.StringUtils;

import com.lumio.auth.api.GoogleOidcProperties;

/** Registers Google as an authorization-code OIDC client with minimal scopes. */
@Configuration
@EnableConfigurationProperties(GoogleOidcProperties.class)
public class GoogleOidcConfig {

	static final String REGISTRATION_ID = "google";
	static final String PROVIDER = "google";
	private static final String EXPECTED_ISSUER = "https://accounts.google.com";
	private static final String AUTHORIZATION_URI = "https://accounts.google.com/o/oauth2/v2/auth";
	private static final String TOKEN_URI = "https://oauth2.googleapis.com/token";
	private static final String JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
	private static final String USER_INFO_URI = "https://openidconnect.googleapis.com/v1/userinfo";

	@Bean
	ClientRegistrationRepository googleClientRegistrationRepository(GoogleOidcProperties properties) {
		requireGoogleConfiguration(properties);

		ClientRegistration registration = ClientRegistration.withRegistrationId(REGISTRATION_ID)
				.clientId(properties.clientId())
				.clientSecret(properties.clientSecret())
				.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.redirectUri(properties.redirectUri())
				.scope("openid", "email", "profile")
				.authorizationUri(AUTHORIZATION_URI)
				.tokenUri(TOKEN_URI)
				.jwkSetUri(JWKS_URI)
				.userInfoUri(USER_INFO_URI)
				.userNameAttributeName("sub")
				.issuerUri(properties.issuer())
				.clientName("Google")
				.clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
				.build();
		return new InMemoryClientRegistrationRepository(registration);
	}

	/**
	 * Google publishes RS256 signing keys. This decoder verifies the ID token
	 * signature against Google's JWKS and validates issuer, audience, and expiry
	 * claims before any account data is used.
	 */
	@Bean
	JwtDecoderFactory<ClientRegistration> googleJwtDecoderFactory() {
		OidcIdTokenDecoderFactory factory = new OidcIdTokenDecoderFactory();
		factory.setJwsAlgorithmResolver(registration -> SignatureAlgorithm.RS256);
		factory.setJwtValidatorFactory(registration -> {
			OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
					JwtValidators.createDefaultWithIssuer(registration.getProviderDetails().getIssuerUri()),
					new OidcIdTokenValidator(registration));
			return validator;
		});
		return factory;
	}

	private static void requireGoogleConfiguration(GoogleOidcProperties properties) {
		if (!EXPECTED_ISSUER.equals(properties.issuer())
				|| !StringUtils.hasText(properties.clientId())
				|| !StringUtils.hasText(properties.clientSecret())
				|| !StringUtils.hasText(properties.redirectUri())) {
			throw new IllegalStateException("Google OIDC is misconfigured. Check lumio.auth.google properties.");
		}
	}

}
