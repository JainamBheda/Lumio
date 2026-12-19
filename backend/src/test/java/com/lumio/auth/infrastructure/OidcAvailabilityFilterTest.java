package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.lumio.auth.api.AuthProperties;
import com.lumio.auth.api.OidcLinkService;
import com.lumio.auth.api.GoogleOidcProperties;
import com.lumio.auth.api.LinkedInOidcProperties;

class OidcAvailabilityFilterTest {

	private static final String START = "/oauth2/authorization/google";

	@Test
	void placeholderCredentialsReturnToSignInInsteadOfGoingToGoogle() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter("local-google-client-id", "local-google-client-secret")
				.doFilter(new MockHttpServletRequest("GET", START), response, chain);

		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:3000/login?oidc=unavailable");
		assertThat(chain.getRequest()).isNull();
	}

	@Test
	void anUnfinishedLinkReturnsToSettingsAndIsDiscarded() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", START);
		request.getSession(true).setAttribute(OidcLinkService.LINK_SESSION_ATTRIBUTE, "pending-link");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter("local-google-client-id", "local-google-client-secret")
				.doFilter(request, response, new MockFilterChain());

		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:3000/settings?oidc=unavailable");
		assertThat(request.getSession().getAttribute(OidcLinkService.LINK_SESSION_ATTRIBUTE)).isNull();
	}

	@Test
	void realCredentialsContinueToGoogle() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter("123.apps.googleusercontent.com", "a-real-secret")
				.doFilter(new MockHttpServletRequest("GET", START), response, chain);

		assertThat(response.getRedirectedUrl()).isNull();
		assertThat(chain.getRequest()).isNotNull();
	}

	@Test
	void linkedInWithoutCredentialsReturnsToSignInAndNamesLinkedIn() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		filter("123.apps.googleusercontent.com", "a-real-secret", new LinkedInOidcProperties("id-only", "", ""))
				.doFilter(new MockHttpServletRequest("GET", "/oauth2/authorization/linkedin"), response, chain);

		assertThat(response.getRedirectedUrl())
				.isEqualTo("http://localhost:3000/login?oidc=unavailable&provider=linkedin");
		assertThat(chain.getRequest()).isNull();
	}

	@Test
	void eachProviderIsCheckedOnItsOwn() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		// Google still has its placeholders; LinkedIn is set up.
		filter("local-google-client-id", "local-google-client-secret")
				.doFilter(new MockHttpServletRequest("GET", "/oauth2/authorization/linkedin"), response, chain);

		assertThat(response.getRedirectedUrl()).isNull();
		assertThat(chain.getRequest()).isNotNull();
	}

	private static OidcAvailabilityFilter filter(String clientId, String clientSecret) {
		return filter(clientId, clientSecret, GoogleOidcTestFixtures.linkedInProperties());
	}

	private static OidcAvailabilityFilter filter(String clientId, String clientSecret,
			LinkedInOidcProperties linkedIn) {
		return new OidcAvailabilityFilter(
				new GoogleOidcProperties("https://accounts.google.com", clientId, clientSecret,
						"http://localhost:8080/login/oauth2/code/google", 10),
				linkedIn,
				new AuthProperties("http://localhost:3000/", List.of(), 10));
	}

}
