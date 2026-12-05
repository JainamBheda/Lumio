package com.lumio.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.lumio.auth.api.AuthProperties;
import com.lumio.auth.api.GoogleOidcLinkService;
import com.lumio.auth.api.GoogleOidcProperties;

class GoogleOidcAvailabilityFilterTest {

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
		request.getSession(true).setAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE, "pending-link");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter("local-google-client-id", "local-google-client-secret")
				.doFilter(request, response, new MockFilterChain());

		assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:3000/settings?oidc=unavailable");
		assertThat(request.getSession().getAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE)).isNull();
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

	private static GoogleOidcAvailabilityFilter filter(String clientId, String clientSecret) {
		return new GoogleOidcAvailabilityFilter(
				new GoogleOidcProperties("https://accounts.google.com", clientId, clientSecret,
						"http://localhost:8080/login/oauth2/code/google", 10),
				new AuthProperties("http://localhost:3000/", List.of(), 10));
	}

}
