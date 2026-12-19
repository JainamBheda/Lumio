package com.lumio.auth.infrastructure;

import java.io.IOException;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.filter.OncePerRequestFilter;

import com.lumio.auth.api.ExtensionKeyService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Signs in one request by its {@code Authorization: Bearer} extension key. Created by {@link SecurityConfig} for the
 * extension's chain only, so a key means nothing anywhere else. Nothing is kept in a session.
 */
final class ExtensionKeyFilter extends OncePerRequestFilter {

	private static final String SCHEME = "Bearer ";

	private final ExtensionKeyService keys;

	ExtensionKeyFilter(ExtensionKeyService keys) {
		this.keys = keys;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header != null && header.startsWith(SCHEME)) {
			keys.account(header.substring(SCHEME.length())).ifPresent(email -> {
				UserDetails account = User.withUsername(email).password("").roles("EXTENSION").build();
				SecurityContext context = SecurityContextHolder.createEmptyContext();
				context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(account, null,
						account.getAuthorities()));
				SecurityContextHolder.setContext(context);
			});
		}
		chain.doFilter(request, response);
	}
}
