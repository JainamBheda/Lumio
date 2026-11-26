package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.oidc.authentication.OidcAuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** Tests Spring Security's OIDC validation against mocked, signed provider responses. */
class GoogleOidcProtocolValidationTest {

	private static final String STATE = "stored-state";
	private static final String NONCE = "stored-nonce";

	private ClientRegistration registration;
	private RSAKey signingKey;
	private OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenClient;
	private OidcUserService userService;
	private OidcAuthorizationCodeAuthenticationProvider provider;

	@BeforeEach
	void setUp() throws JOSEException {
		registration = GoogleOidcTestFixtures.registration();
		signingKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
		tokenClient = mock(OAuth2AccessTokenResponseClient.class);
		userService = mock(OidcUserService.class);
		when(userService.loadUser(any())).thenReturn(
				GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken()));
		provider = new OidcAuthorizationCodeAuthenticationProvider(tokenClient, userService);
		provider.setJwtDecoderFactory(decoderFactory(signingKey));
	}

	@Test
	void acceptsSignedAuthorizationCodeResponseWithMatchingStateAndNonce() throws Exception {
		stubTokenResponse(signedIdToken(signingKey, GoogleOidcTestFixtures.ISSUER,
				GoogleOidcTestFixtures.CLIENT_ID, future(), GoogleOidcTestFixtures.nonceHash(NONCE)));

		org.springframework.security.core.Authentication result = provider.authenticate(authentication(STATE, NONCE));

		assertThat(result.isAuthenticated()).isTrue();
		assertThat(result.getPrincipal()).isInstanceOf(OidcUser.class);
		verify(tokenClient).getTokenResponse(any());
	}

	@Test
	void rejectsMismatchedStateBeforeExchangingTheCode() {
		assertThatThrownBy(() -> provider.authenticate(authentication("attacker-state", NONCE)))
				.isInstanceOf(OAuth2AuthenticationException.class)
				.satisfies(exception -> assertThat(((OAuth2AuthenticationException) exception)
						.getError().getErrorCode()).isEqualTo("invalid_state_parameter"));
		verifyNoInteractions(tokenClient);
	}

	@Test
	void rejectsTokenWithInvalidSignature() throws Exception {
		RSAKey attackerKey = new RSAKeyGenerator(2048).keyID("attacker-key").generate();
		stubTokenResponse(signedIdToken(attackerKey, GoogleOidcTestFixtures.ISSUER,
				GoogleOidcTestFixtures.CLIENT_ID, future(), GoogleOidcTestFixtures.nonceHash(NONCE)));

		assertInvalidIdToken();
	}

	@Test
	void rejectsTokenWithWrongIssuer() throws Exception {
		stubTokenResponse(signedIdToken(signingKey, "https://evil.example",
				GoogleOidcTestFixtures.CLIENT_ID, future(), GoogleOidcTestFixtures.nonceHash(NONCE)));

		assertInvalidIdToken();
	}

	@Test
	void rejectsTokenWithWrongAudience() throws Exception {
		stubTokenResponse(signedIdToken(signingKey, GoogleOidcTestFixtures.ISSUER,
				"another-client", future(), GoogleOidcTestFixtures.nonceHash(NONCE)));

		assertInvalidIdToken();
	}

	@Test
	void rejectsExpiredToken() throws Exception {
		stubTokenResponse(signedIdToken(signingKey, GoogleOidcTestFixtures.ISSUER,
				GoogleOidcTestFixtures.CLIENT_ID, Instant.now().minusSeconds(3600),
				GoogleOidcTestFixtures.nonceHash(NONCE)));

		assertInvalidIdToken();
	}

	@Test
	void rejectsMismatchedNonce() throws Exception {
		stubTokenResponse(signedIdToken(signingKey, GoogleOidcTestFixtures.ISSUER,
				GoogleOidcTestFixtures.CLIENT_ID, future(),
				GoogleOidcTestFixtures.nonceHash("different-nonce")));

		assertOAuth2Error("invalid_nonce");
	}

	@Test
	void rejectsMissingNonce() throws Exception {
		stubTokenResponse(signedIdToken(signingKey, GoogleOidcTestFixtures.ISSUER,
				GoogleOidcTestFixtures.CLIENT_ID, future(), null));

		assertOAuth2Error("invalid_nonce");
	}

	private void assertInvalidIdToken() {
		assertOAuth2Error("invalid_id_token");
	}

	private void assertOAuth2Error(String expectedCode) {
		assertThatThrownBy(() -> provider.authenticate(authentication(STATE, NONCE)))
				.isInstanceOf(OAuth2AuthenticationException.class)
				.satisfies(exception -> assertThat(((OAuth2AuthenticationException) exception)
						.getError().getErrorCode()).isEqualTo(expectedCode));
	}

	private JwtDecoderFactory<ClientRegistration> decoderFactory(RSAKey key) throws JOSEException {
		var publicKey = key.toRSAPublicKey();
		return client -> {
			NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey).build();
			OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
					JwtValidators.createDefaultWithIssuer(client.getProviderDetails().getIssuerUri()),
					new OidcIdTokenValidator(client));
			decoder.setJwtValidator(validator);
			return decoder;
		};
	}

	private void stubTokenResponse(String idToken) {
		OAuth2AccessTokenResponse response = OAuth2AccessTokenResponse.withToken("test-access-token")
				.tokenType(OAuth2AccessToken.TokenType.BEARER)
				.expiresIn(3600)
				.additionalParameters(Map.of("id_token", idToken))
				.build();
		when(tokenClient.getTokenResponse(any())).thenReturn(response);
	}

	private OAuth2LoginAuthenticationToken authentication(String responseState, String requestNonce) {
		OAuth2AuthorizationRequest authorizationRequest = OAuth2AuthorizationRequest.authorizationCode()
				.authorizationUri(GoogleOidcTestFixtures.ISSUER + "/o/oauth2/v2/auth")
				.clientId(GoogleOidcTestFixtures.CLIENT_ID)
				.redirectUri(GoogleOidcTestFixtures.REDIRECT_URI)
				.scopes(Set.of("openid", "email", "profile"))
				.state(STATE)
				.attributes(Map.of(OidcParameterNames.NONCE, requestNonce))
				.build();
		OAuth2AuthorizationResponse authorizationResponse = OAuth2AuthorizationResponse.success("test-code")
				.redirectUri(GoogleOidcTestFixtures.REDIRECT_URI)
				.state(responseState)
				.build();
		return new OAuth2LoginAuthenticationToken(registration,
				new OAuth2AuthorizationExchange(authorizationRequest, authorizationResponse));
	}

	private String signedIdToken(RSAKey key, String issuer, String audience, Instant expiresAt, String nonce)
			throws JOSEException {
		Instant issuedAt = Instant.now().minusSeconds(30);
		JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
				.issuer(issuer)
				.audience(audience)
				.subject(GoogleOidcTestFixtures.SUBJECT)
				.issueTime(Date.from(issuedAt))
				.expirationTime(Date.from(expiresAt))
				.claim("email", GoogleOidcTestFixtures.EMAIL)
				.claim("email_verified", true);
		if (nonce != null) {
			claims.claim("nonce", nonce);
		}
		SignedJWT jwt = new SignedJWT(
				new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
		jwt.sign(new RSASSASigner(key));
		return jwt.serialize();
	}

	private Instant future() {
		return Instant.now().plusSeconds(3600);
	}

}
