package com.lumio.auth.infrastructure;

import java.io.IOException;
import java.time.Clock;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import com.lumio.auth.api.AuthProperties;
import com.lumio.auth.api.AuthSessionService;
import com.lumio.auth.api.GoogleOidcAccountService;
import com.lumio.auth.api.GoogleOidcLinkService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/** Completes a Google login or explicit link with a redirect to the frontend. */
@Component
public final class GoogleOidcAuthenticationHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

	private static final Logger log = LoggerFactory.getLogger(GoogleOidcAuthenticationHandler.class);

	private final ClientRegistrationRepository registrations;
	private final GoogleOidcClaimsValidator claimsValidator;
	private final GoogleOidcAccountService accounts;
	private final GoogleOidcLinkService links;
	private final AuthSessionService sessions;
	private final AuthProperties properties;
	private final Clock clock;

	public GoogleOidcAuthenticationHandler(ClientRegistrationRepository registrations,
			GoogleOidcClaimsValidator claimsValidator, GoogleOidcAccountService accounts,
			GoogleOidcLinkService links, AuthSessionService sessions, AuthProperties properties, Clock clock) {
		this.registrations = registrations;
		this.claimsValidator = claimsValidator;
		this.accounts = accounts;
		this.links = links;
		this.sessions = sessions;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
			Authentication authentication) throws IOException, ServletException {
		String linkToken = takeLinkToken(request);
		boolean linking = linkToken != null;
		try {
			OidcUser user = oidcUser(authentication);
			ClientRegistration registration = registration();
			claimsValidator.validate(user, registration);

			UserDetails principal;
			if (linking) {
				UUID userId = links.consume(linkToken, user.getEmail());
				principal = accounts.linkAndSignIn(userId, user, registration);
			}
			else {
				principal = accounts.signIn(user, registration);
			}

			Authentication established = UsernamePasswordAuthenticationToken.authenticated(
					principal, null, principal.getAuthorities());
			sessions.establish(request, response, established);
			redirect(response, linking ? "/settings?oidc=linked" : "/login?oidc=success");
		}
		catch (ApiException exception) {
			// Only the fixed code is logged. Never log claims, tokens, or email addresses.
			log.warn("Google OIDC sign-in rejected ({})", exception.code());
			String status = ErrorCodes.ACCOUNT_LINK_REQUIRED.equals(exception.code())
					? "link-required" : "failed";
			redirect(response, linking ? "/settings?oidc=" + status : "/login?oidc=" + status);
		}
		catch (OAuth2AuthenticationException | IllegalArgumentException exception) {
			log.warn("Google OIDC sign-in rejected ({})", exception.getClass().getSimpleName());
			redirect(response, linking ? "/settings?oidc=failed" : "/login?oidc=failed");
		}
		catch (RuntimeException exception) {
			// No exception message can reach the log: provider text and claims may be
			// embedded in it. Only the fixed type name is recorded.
			log.warn("Google OIDC sign-in failed ({})", exception.getClass().getSimpleName());
			redirect(response, linking ? "/settings?oidc=failed" : "/login?oidc=failed");
		}
	}

	@Override
	public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException exception) throws IOException, ServletException {
		boolean linking = takeLinkToken(request) != null;
		// The exception can contain provider error descriptions; log its type only.
		log.warn("Google OIDC callback rejected ({})", exception.getClass().getSimpleName());
		redirect(response, linking ? "/settings?oidc=failed" : "/login?oidc=failed");
	}

	private OidcUser oidcUser(Authentication authentication) {
		if (!(authentication instanceof OAuth2AuthenticationToken token)
				|| !GoogleOidcConfig.REGISTRATION_ID.equals(token.getAuthorizedClientRegistrationId())
				|| !(token.getPrincipal() instanceof OidcUser user)) {
			throw new IllegalArgumentException("Unexpected OIDC authentication");
		}
		return user;
	}

	private ClientRegistration registration() {
		ClientRegistration registration = registrations.findByRegistrationId(GoogleOidcConfig.REGISTRATION_ID);
		if (registration == null) {
			throw new IllegalArgumentException("OIDC client is unavailable");
		}
		return registration;
	}

	private static String takeLinkToken(HttpServletRequest request) {
		HttpSession session = request.getSession(false);
		if (session == null) {
			return null;
		}
		Object value = session.getAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE);
		session.removeAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE);
		return value instanceof String token && !token.isBlank() ? token : null;
	}

	private void redirect(HttpServletResponse response, String path) throws IOException {
		String base = properties.baseUrl() == null ? "" : properties.baseUrl().replaceAll("/+$", "");
		response.sendRedirect(base + path);
	}

}
