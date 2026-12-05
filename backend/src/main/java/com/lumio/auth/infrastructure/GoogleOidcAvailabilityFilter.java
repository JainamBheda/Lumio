package com.lumio.auth.infrastructure;

import java.io.IOException;

import org.springframework.web.filter.OncePerRequestFilter;

import com.lumio.auth.api.AuthProperties;
import com.lumio.auth.api.GoogleOidcLinkService;
import com.lumio.auth.api.GoogleOidcProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Without real Google credentials, sends the browser back to the app with a clear
 * status instead of on to a Google error page. Added to the chain by
 * {@link SecurityConfig} rather than as a bean, so it runs only there.
 */
final class GoogleOidcAvailabilityFilter extends OncePerRequestFilter {

	private static final String START_PATH = "/oauth2/authorization/google";

	private final GoogleOidcProperties google;
	private final AuthProperties auth;

	GoogleOidcAvailabilityFilter(GoogleOidcProperties google, AuthProperties auth) {
		this.google = google;
		this.auth = auth;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return google.configured()
				|| !request.getRequestURI().equals(request.getContextPath() + START_PATH);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		HttpSession session = request.getSession(false);
		boolean linking = session != null
				&& session.getAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE) != null;
		if (linking) {
			session.removeAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE);
		}
		String base = auth.baseUrl() == null ? "" : auth.baseUrl().replaceAll("/+$", "");
		response.sendRedirect(base + (linking ? "/settings" : "/login") + "?oidc=unavailable");
	}

}
