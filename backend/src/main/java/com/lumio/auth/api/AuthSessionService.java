package com.lumio.auth.api;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Creates, clears, and revokes the server-side sessions used by the browser.
 *
 * <p>Sessions live in this process, so the revocation counter does too. A shared
 * session store would need a shared counter.
 */
@Service
public final class AuthSessionService {

	private static final String GENERATION_ATTRIBUTE = "lumio.session.generation";

	private final SecurityContextRepository securityContextRepository;
	private final Map<String, Long> generations = new ConcurrentHashMap<>();

	public AuthSessionService(SecurityContextRepository securityContextRepository) {
		this.securityContextRepository = securityContextRepository;
	}

	/** Replaces any prior session id before storing the authenticated context. */
	public void establish(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
		HttpSession existing = request.getSession(false);
		if (existing != null) {
			existing.invalidate();
		}
		request.getSession(true).setAttribute(GENERATION_ATTRIBUTE, generation(authentication.getName()));

		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);
		securityContextRepository.saveContext(context, request, response);
	}

	/** Ends every existing session for an account, for example after a password reset. */
	public void revokeAll(String email) {
		generations.merge(email, 1L, Long::sum);
	}

	public boolean isRevoked(HttpSession session, String email) {
		Object issued = session.getAttribute(GENERATION_ATTRIBUTE);
		return generation(email) != (issued instanceof Long value ? value : 0L);
	}

	private long generation(String email) {
		return generations.getOrDefault(email, 0L);
	}

	public void clear(HttpServletRequest request, HttpServletResponse response) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		new SecurityContextLogoutHandler().logout(request, response, authentication);
		SecurityContextHolder.clearContext();
	}

}
