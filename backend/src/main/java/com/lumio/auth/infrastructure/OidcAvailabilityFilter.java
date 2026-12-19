package com.lumio.auth.infrastructure;

import java.io.IOException;

import org.springframework.web.filter.OncePerRequestFilter;

import com.lumio.auth.api.AuthProperties;
import com.lumio.auth.api.GoogleOidcProperties;
import com.lumio.auth.api.LinkedInOidcProperties;
import com.lumio.auth.api.OidcLinkService;
import com.lumio.auth.domain.OidcProvider;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Without real credentials for a provider, sends the browser back to the app with a
 * clear status instead of on to the provider's error page. Added to the chain by
 * {@link SecurityConfig} rather than as a bean, so it runs only there.
 */
final class OidcAvailabilityFilter extends OncePerRequestFilter {

	private final GoogleOidcProperties google;
	private final LinkedInOidcProperties linkedIn;
	private final AuthProperties auth;

	OidcAvailabilityFilter(GoogleOidcProperties google, LinkedInOidcProperties linkedIn, AuthProperties auth) {
		this.google = google;
		this.linkedIn = linkedIn;
		this.auth = auth;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return unavailable(request) == null;
	}

	/** The provider this request would start a sign-in with, when its credentials are missing. */
	private OidcProvider unavailable(HttpServletRequest request) {
		if (!google.configured() && starts(request, OidcProvider.GOOGLE)) {
			return OidcProvider.GOOGLE;
		}
		return !linkedIn.configured() && starts(request, OidcProvider.LINKEDIN) ? OidcProvider.LINKEDIN : null;
	}

	private static boolean starts(HttpServletRequest request, OidcProvider provider) {
		return request.getRequestURI().equals(
				request.getContextPath() + OidcClientConfig.AUTHORIZATION_BASE_URI + "/" + provider.id());
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		HttpSession session = request.getSession(false);
		boolean linking = session != null
				&& session.getAttribute(OidcLinkService.LINK_SESSION_ATTRIBUTE) != null;
		if (linking) {
			session.removeAttribute(OidcLinkService.LINK_SESSION_ATTRIBUTE);
		}
		String base = auth.baseUrl() == null ? "" : auth.baseUrl().replaceAll("/+$", "");
		response.sendRedirect(base + OidcAuthenticationHandler.status(unavailable(request), linking, "unavailable"));
	}

}
