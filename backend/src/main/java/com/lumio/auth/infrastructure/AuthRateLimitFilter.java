package com.lumio.auth.infrastructure;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.lumio.common.error.ErrorCodes;
import com.lumio.common.web.ApiProblemFactory;
import com.lumio.common.web.ProblemResponseWriter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Applies small, fixed request budgets to credential and token endpoints. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public final class AuthRateLimitFilter extends OncePerRequestFilter {

	private static final String GENERIC_DETAIL = "Too many requests. Try again later.";

	private final AuthRateLimitProperties properties;
	private final InMemoryAuthRateLimiter limiter;
	private final ProblemResponseWriter problemWriter;

	public AuthRateLimitFilter(AuthRateLimitProperties properties, InMemoryAuthRateLimiter limiter,
			ProblemResponseWriter problemWriter) {
		this.properties = properties;
		this.limiter = limiter;
		this.problemWriter = problemWriter;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !properties.enabled()
				|| !"POST".equalsIgnoreCase(request.getMethod())
				|| policyFor(requestPath(request)) == null;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		Policy policy = policyFor(requestPath(request));
		if (policy == null) {
			filterChain.doFilter(request, response);
			return;
		}

		InMemoryAuthRateLimiter.Decision decision = limiter.tryAcquire(
				policy.bucket(), clientId(request), policy.limit(), policy.window());
		if (decision.allowed()) {
			filterChain.doFilter(request, response);
			return;
		}

		response.setHeader("Retry-After", String.valueOf(Math.max(1, decision.retryAfter().toSeconds())));
		problemWriter.write(response, ApiProblemFactory.create(HttpStatus.TOO_MANY_REQUESTS,
				ErrorCodes.RATE_LIMITED, "Too many requests", GENERIC_DETAIL, List.of()));
	}

	private Policy policyFor(String path) {
		if (path == null) {
			return null;
		}
		return switch (path) {
			case "/api/v1/auth/login", "/api/v1/auth/google/link/start", "/api/v1/auth/linkedin/link/start",
					"/api/v1/account/delete" -> new Policy("login", properties.loginAttempts(),
					Duration.ofMinutes(properties.loginWindowMinutes()));
			case "/api/v1/auth/register", "/api/v1/auth/password-reset/request" -> new Policy("email-request", properties.requestAttempts(),
							Duration.ofMinutes(properties.requestWindowMinutes()));
			case "/api/v1/auth/password-reset/confirm" ->
				new Policy("token-confirm", properties.confirmationAttempts(),
						Duration.ofMinutes(properties.confirmationWindowMinutes()));
			// Public opt-out: one budget for emailed links, one for confirmations.
			case "/api/v1/opt-out/request" -> new Policy("opt-out-request", properties.requestAttempts(),
					Duration.ofMinutes(properties.requestWindowMinutes()));
			case "/api/v1/opt-out" -> new Policy("opt-out-confirm", properties.confirmationAttempts(),
					Duration.ofMinutes(properties.confirmationWindowMinutes()));
			default -> null;
		};
	}

	/** MockMvc leaves servletPath empty, so use the context-relative request URI. */
	private static String requestPath(HttpServletRequest request) {
		String uri = request.getRequestURI();
		String contextPath = request.getContextPath();
		if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
			return uri.substring(contextPath.length());
		}
		return uri;
	}

	private static String clientId(HttpServletRequest request) {
		String address = request.getRemoteAddr();
		return address == null || address.isBlank() ? "unknown" : address;
	}

	private record Policy(String bucket, int limit, Duration window) {
	}

}
