package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import com.lumio.auth.api.AuthProperties;
import com.lumio.auth.api.AuthSessionService;
import com.lumio.auth.api.GoogleOidcAccountService;
import com.lumio.auth.api.GoogleOidcLinkService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Verifies that OIDC outcomes create a normal app session and safe frontend redirects. */
class GoogleOidcAuthenticationHandlerTest {

	private static final String RAW_LINK_TOKEN = "r".repeat(43);

	private ClientRegistration registration;
	private GoogleOidcClaimsValidator claimsValidator;
	private GoogleOidcAccountService accounts;
	private GoogleOidcLinkService links;
	private AuthSessionService sessions;
	private GoogleOidcAuthenticationHandler handler;
	private UserDetails principal;
	private OidcUser user;
	private OAuth2AuthenticationToken authentication;

	@BeforeEach
	void setUp() {
		registration = GoogleOidcTestFixtures.registration();
		ClientRegistrationRepository registrations = mock(ClientRegistrationRepository.class);
		when(registrations.findByRegistrationId("google")).thenReturn(registration);
		claimsValidator = mock(GoogleOidcClaimsValidator.class);
		accounts = mock(GoogleOidcAccountService.class);
		links = mock(GoogleOidcLinkService.class);
		sessions = mock(AuthSessionService.class);
		AuthProperties properties = new AuthProperties("http://localhost:3000/", List.of(), 10, 10);
		handler = new GoogleOidcAuthenticationHandler(registrations, claimsValidator, accounts,
				links, sessions, properties, Clock.fixed(GoogleOidcTestFixtures.NOW, ZoneOffset.UTC));
		principal = User.withUsername(GoogleOidcTestFixtures.EMAIL).password("").roles("USER").build();
		user = GoogleOidcTestFixtures.oidcUser(GoogleOidcTestFixtures.idToken());
		authentication = new OAuth2AuthenticationToken(user, List.of(), "google");
	}

	@Test
	void successfulSignInEstablishesUserDetailsSessionAndRedirects() throws Exception {
		when(accounts.signIn(user, registration)).thenReturn(principal);
		MockHttpServletRequest request = new MockHttpServletRequest();
		MockHttpServletResponse response = new MockHttpServletResponse();

		handler.onAuthenticationSuccess(request, response, authentication);

		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:3000/login?oidc=success");
		ArgumentCaptor<Authentication> established = ArgumentCaptor.forClass(Authentication.class);
		verify(sessions).establish(eq(request), eq(response), established.capture());
		assertThat(established.getValue()).isInstanceOf(UsernamePasswordAuthenticationToken.class);
		assertThat(established.getValue().getPrincipal()).isEqualTo(principal);
		verify(claimsValidator).validate(user, registration);
	}

	@Test
	void successfulLinkConsumesSessionTokenAndRedirectsToSettings() throws Exception {
		UUID userId = UUID.randomUUID();
		MockHttpServletRequest request = new MockHttpServletRequest();
		MockHttpSession session = new MockHttpSession();
		session.setAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE, RAW_LINK_TOKEN);
		request.setSession(session);
		when(links.consume(RAW_LINK_TOKEN, GoogleOidcTestFixtures.EMAIL)).thenReturn(userId);
		when(accounts.linkAndSignIn(userId, user, registration)).thenReturn(principal);
		MockHttpServletResponse response = new MockHttpServletResponse();

		handler.onAuthenticationSuccess(request, response, authentication);

		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:3000/settings?oidc=linked");
		assertThat(session.getAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE)).isNull();
		verify(links).consume(RAW_LINK_TOKEN, GoogleOidcTestFixtures.EMAIL);
		verify(sessions).establish(eq(request), eq(response), any());
		verify(accounts, never()).signIn(any(), any());
	}

	@Test
	void existingEmailRedirectsToExplicitLinkInstruction() throws Exception {
		when(accounts.signIn(user, registration)).thenThrow(new ApiException(409,
				ErrorCodes.ACCOUNT_LINK_REQUIRED, "Link required", "Sign in with your password first."));
		MockHttpServletRequest request = new MockHttpServletRequest();
		MockHttpServletResponse response = new MockHttpServletResponse();

		handler.onAuthenticationSuccess(request, response, authentication);

		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:3000/login?oidc=link-required");
		verifyNoInteractions(sessions);
	}

	@Test
	void callbackFailureRemovesAnyPendingLinkToken() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest();
		MockHttpSession session = new MockHttpSession();
		session.setAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE, RAW_LINK_TOKEN);
		request.setSession(session);
		MockHttpServletResponse response = new MockHttpServletResponse();

		handler.onAuthenticationFailure(request, response,
				new OAuth2AuthenticationException(new OAuth2Error("invalid_state_parameter")));

		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:3000/settings?oidc=failed");
		assertThat(session.getAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE)).isNull();
		verifyNoInteractions(sessions);
	}

}
