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
import com.lumio.auth.api.OidcAccountService;
import com.lumio.auth.api.OidcLinkService;
import com.lumio.auth.domain.OidcProvider;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/** Completes a Google or LinkedIn login, or an explicit link, with a redirect to the frontend. */
@Component
public final class OidcAuthenticationHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

	private static final Logger log = LoggerFactory.getLogger(OidcAuthenticationHandler.class);

	private final ClientRegistrationRepository registrations;
	private final OidcClaimsValidator claimsValidator;
	private final OidcAccountService accounts;
	private final OidcLinkService links;
	private final AuthSessionService sessions;
	private final AuthProperties properties;
	private final Clock clock;

	public OidcAuthenticationHandler(ClientRegistrationRepository registrations,
			OidcClaimsValidator claimsValidator, OidcAccountService accounts,
			OidcLinkService links, AuthSessionService sessions, AuthProperties properties, Clock clock) {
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
		OidcProvider provider = provider(request);
		try {
			OidcUser user = oidcUser(authentication, provider);
			ClientRegistration registration = registration(provider);
			claimsValidator.validate(user, registration);

			UserDetails principal;
			if (linking) {
				UUID userId = links.consume(provider, linkToken, user.getEmail());
				principal = accounts.linkAndSignIn(userId, user, registration);
			}
			else {
				principal = accounts.signIn(user, registration);
			}

			Authentication established = UsernamePasswordAuthenticationToken.authenticated(
					principal, null, principal.getAuthorities());
			sessions.establish(request, response, established);
			redirect(response, linking ? status(provider, true, "linked") : "/jobs");
		}
		catch (ApiException exception) {
			// Only the fixed code is logged. Never log claims, tokens, or email addresses.
			log.warn("{} OIDC sign-in rejected ({})", provider.displayName(), exception.code());
			redirect(response, status(provider, linking,
					ErrorCodes.ACCOUNT_LINK_REQUIRED.equals(exception.code()) ? "link-required" : "failed"));
		}
		catch (OAuth2AuthenticationException | IllegalArgumentException exception) {
			log.warn("{} OIDC sign-in rejected ({})", provider.displayName(), exception.getClass().getSimpleName());
			redirect(response, status(provider, linking, "failed"));
		}
		catch (RuntimeException exception) {
			// No exception message can reach the log: provider text and claims may be
			// embedded in it. Only the fixed type name is recorded.
			log.warn("{} OIDC sign-in failed ({})", provider.displayName(), exception.getClass().getSimpleName());
			redirect(response, status(provider, linking, "failed"));
		}
	}

	@Override
	public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException exception) throws IOException, ServletException {
		boolean linking = takeLinkToken(request) != null;
		OidcProvider provider = provider(request);
		// The exception can contain provider error descriptions; log its type only.
		log.warn("{} OIDC callback rejected ({})", provider.displayName(), exception.getClass().getSimpleName());
		redirect(response, status(provider, linking, "failed"));
	}

	/** The provider named by the callback path; Google for any other path. */
	private static OidcProvider provider(HttpServletRequest request) {
		String uri = request.getRequestURI();
		return OidcProvider.fromId(uri.substring(uri.lastIndexOf('/') + 1)).orElse(OidcProvider.GOOGLE);
	}

	/** Where the browser goes with an outcome. The frontend reads a status without a provider as Google's. */
	static String status(OidcProvider provider, boolean linking, String status) {
		return (linking ? "/settings" : "/login") + "?oidc=" + status
				+ (provider == OidcProvider.GOOGLE ? "" : "&provider=" + provider.id());
	}

	private static OidcUser oidcUser(Authentication authentication, OidcProvider provider) {
		if (!(authentication instanceof OAuth2AuthenticationToken token)
				|| !provider.id().equals(token.getAuthorizedClientRegistrationId())
				|| !(token.getPrincipal() instanceof OidcUser user)) {
			throw new IllegalArgumentException("Unexpected OIDC authentication");
		}
		return user;
	}

	private ClientRegistration registration(OidcProvider provider) {
		ClientRegistration registration = registrations.findByRegistrationId(provider.id());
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
		Object value = session.getAttribute(OidcLinkService.LINK_SESSION_ATTRIBUTE);
		session.removeAttribute(OidcLinkService.LINK_SESSION_ATTRIBUTE);
		return value instanceof String token && !token.isBlank() ? token : null;
	}

	private void redirect(HttpServletResponse response, String path) throws IOException {
		String base = properties.baseUrl() == null ? "" : properties.baseUrl().replaceAll("/+$", "");
		response.sendRedirect(base + path);
	}

}
