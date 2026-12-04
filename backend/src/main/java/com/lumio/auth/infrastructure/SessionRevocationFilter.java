package com.lumio.auth.infrastructure;

import java.io.IOException;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.lumio.auth.api.AuthSessionService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Drops sessions that were revoked after they were issued. Created by
 * {@link SecurityConfig} rather than as a bean, so it runs only inside the
 * security chain.
 */
final class SessionRevocationFilter extends OncePerRequestFilter {

	private final AuthSessionService sessions;

	SessionRevocationFilter(AuthSessionService sessions) {
		this.sessions = sessions;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		HttpSession session = request.getSession(false);
		if (session != null) {
			Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
			if (authentication != null && sessions.isRevoked(session, authentication.getName())) {
				SecurityContextHolder.clearContext();
				session.invalidate();
			}
		}
		filterChain.doFilter(request, response);
	}

}
