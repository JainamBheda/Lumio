package com.lumio.auth.infrastructure;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.endpoint.DefaultMapOAuth2AccessTokenResponseConverter;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import com.lumio.auth.api.GoogleOidcProperties;
import com.lumio.auth.api.LinkedInOidcProperties;
import com.lumio.auth.domain.OidcProvider;

/**
 * Registers Google and, when it is configured, LinkedIn as authorization-code OIDC clients with minimal scopes.
 *
 * <p>LinkedIn differs from the standard in four ways, each handled here for LinkedIn alone: it rejects a token request
 * that carries a PKCE verifier, it does not return the {@code nonce}, it takes the client secret only in the request
 * body, and it can leave {@code token_type} out of the token response. See docs/linkedin-oidc.md.
 */
@Configuration
@EnableConfigurationProperties({GoogleOidcProperties.class, LinkedInOidcProperties.class})
public class OidcClientConfig {

	static final String AUTHORIZATION_BASE_URI = "/oauth2/authorization";

	private static final String GOOGLE_ISSUER = "https://accounts.google.com";
	private static final String GOOGLE_AUTHORIZATION_URI = "https://accounts.google.com/o/oauth2/v2/auth";
	private static final String GOOGLE_TOKEN_URI = "https://oauth2.googleapis.com/token";
	private static final String GOOGLE_JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";
	private static final String GOOGLE_USER_INFO_URI = "https://openidconnect.googleapis.com/v1/userinfo";

	// From https://www.linkedin.com/oauth/.well-known/openid-configuration. LinkedIn's written docs show the issuer
	// without "/oauth"; ID tokens carry the discovery document's value.
	private static final String LINKEDIN_ISSUER = "https://www.linkedin.com/oauth";
	private static final String LINKEDIN_AUTHORIZATION_URI = "https://www.linkedin.com/oauth/v2/authorization";
	private static final String LINKEDIN_TOKEN_URI = "https://www.linkedin.com/oauth/v2/accessToken";
	private static final String LINKEDIN_JWKS_URI = "https://www.linkedin.com/oauth/openid/jwks";
	private static final String LINKEDIN_USER_INFO_URI = "https://api.linkedin.com/v2/userinfo";

	@Bean
	ClientRegistrationRepository oidcClientRegistrationRepository(GoogleOidcProperties google,
			LinkedInOidcProperties linkedIn) {
		List<ClientRegistration> registrations = new ArrayList<>();
		registrations.add(google(google));
		if (linkedIn.configured()) {
			registrations.add(linkedIn(linkedIn));
		}
		return new InMemoryClientRegistrationRepository(registrations);
	}

	private static ClientRegistration google(GoogleOidcProperties properties) {
		requireGoogleConfiguration(properties);
		return ClientRegistration.withRegistrationId(OidcProvider.GOOGLE.id())
				.clientId(properties.clientId())
				.clientSecret(properties.clientSecret())
				.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.redirectUri(properties.redirectUri())
				.scope("openid", "email", "profile")
				.authorizationUri(GOOGLE_AUTHORIZATION_URI)
				.tokenUri(GOOGLE_TOKEN_URI)
				.jwkSetUri(GOOGLE_JWKS_URI)
				.userInfoUri(GOOGLE_USER_INFO_URI)
				.userNameAttributeName("sub")
				.issuerUri(properties.issuer())
				.clientName(OidcProvider.GOOGLE.displayName())
				.clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
				.build();
	}

	private static ClientRegistration linkedIn(LinkedInOidcProperties properties) {
		if (!StringUtils.hasText(properties.redirectUri())) {
			throw new IllegalStateException("LinkedIn OIDC is misconfigured. Set lumio.auth.linkedin.redirect-uri.");
		}
		return ClientRegistration.withRegistrationId(OidcProvider.LINKEDIN.id())
				.clientId(properties.clientId())
				.clientSecret(properties.clientSecret())
				.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.redirectUri(properties.redirectUri())
				// Not "profile": sign-in uses only the subject and the email address.
				.scope("openid", "email")
				.authorizationUri(LINKEDIN_AUTHORIZATION_URI)
				.tokenUri(LINKEDIN_TOKEN_URI)
				.jwkSetUri(LINKEDIN_JWKS_URI)
				.userInfoUri(LINKEDIN_USER_INFO_URI)
				.userNameAttributeName("sub")
				.issuerUri(LINKEDIN_ISSUER)
				.clientName(OidcProvider.LINKEDIN.displayName())
				.clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(false).build())
				.build();
	}

	/**
	 * Starts every sign-in with a session-bound {@code state}, and a {@code nonce} for Google. LinkedIn never returns the
	 * nonce, so sending one would make every LinkedIn sign-in fail the nonce check.
	 */
	@Bean
	OAuth2AuthorizationRequestResolver oidcAuthorizationRequestResolver(ClientRegistrationRepository registrations) {
		DefaultOAuth2AuthorizationRequestResolver resolver =
				new DefaultOAuth2AuthorizationRequestResolver(registrations, AUTHORIZATION_BASE_URI);
		resolver.setAuthorizationRequestCustomizer(request -> request.attributes(attributes -> {
			if (OidcProvider.LINKEDIN.id().equals(attributes.get(OAuth2ParameterNames.REGISTRATION_ID))) {
				attributes.remove(OidcParameterNames.NONCE);
				request.additionalParameters(parameters -> parameters.remove(OidcParameterNames.NONCE));
			}
		}));
		return resolver;
	}

	@Bean
	OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> oidcTokenResponseClient() {
		RestClientAuthorizationCodeTokenResponseClient standard = new RestClientAuthorizationCodeTokenResponseClient();
		RestClientAuthorizationCodeTokenResponseClient linkedIn = linkedInTokenResponseClient();
		return request -> isLinkedIn(request.getClientRegistration())
				? linkedIn.getTokenResponse(request) : standard.getTokenResponse(request);
	}

	/** The standard client, except that a response without {@code token_type} is read as a bearer token. */
	private static RestClientAuthorizationCodeTokenResponseClient linkedInTokenResponseClient() {
		DefaultMapOAuth2AccessTokenResponseConverter standard = new DefaultMapOAuth2AccessTokenResponseConverter();
		OAuth2AccessTokenResponseHttpMessageConverter converter = new OAuth2AccessTokenResponseHttpMessageConverter();
		converter.setAccessTokenResponseConverter(response -> {
			Map<String, Object> completed = new HashMap<>(response);
			completed.putIfAbsent(OAuth2ParameterNames.TOKEN_TYPE, OAuth2AccessToken.TokenType.BEARER.getValue());
			return standard.convert(completed);
		});
		RestClientAuthorizationCodeTokenResponseClient client = new RestClientAuthorizationCodeTokenResponseClient();
		client.setRestClient(RestClient.builder()
				.configureMessageConverters(converters -> {
					converters.addCustomConverter(new FormHttpMessageConverter());
					converters.addCustomConverter(converter);
				})
				.defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
				.build());
		return client;
	}

	/** Asks LinkedIn's userinfo endpoint only when the ID token doesn't already say what sign-in needs. */
	@Bean
	OidcUserService oidcUserService() {
		OidcUserService service = new OidcUserService();
		service.setRetrieveUserInfo(request -> !isLinkedIn(request.getClientRegistration()) || !hasEmailClaims(request));
		return service;
	}

	/**
	 * Google and LinkedIn both publish RS256 signing keys. This decoder verifies the ID token signature against the
	 * provider's JWKS and validates issuer, audience, and expiry claims before any account data is used.
	 */
	@Bean
	JwtDecoderFactory<ClientRegistration> oidcJwtDecoderFactory() {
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

	private static boolean isLinkedIn(ClientRegistration registration) {
		return OidcProvider.LINKEDIN.id().equals(registration.getRegistrationId());
	}

	private static boolean hasEmailClaims(OidcUserRequest request) {
		return request.getIdToken().getEmail() != null && request.getIdToken().getEmailVerified() != null;
	}

	private static void requireGoogleConfiguration(GoogleOidcProperties properties) {
		if (!GOOGLE_ISSUER.equals(properties.issuer())
				|| !StringUtils.hasText(properties.clientId())
				|| !StringUtils.hasText(properties.clientSecret())
				|| !StringUtils.hasText(properties.redirectUri())) {
			throw new IllegalStateException("Google OIDC is misconfigured. Check lumio.auth.google properties.");
		}
	}

}
