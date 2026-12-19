package com.lumio.auth.infrastructure;

import java.time.Clock;
import java.util.List;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.core.Authentication;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.lumio.auth.api.AuthProperties;
import com.lumio.auth.api.AuthSessionService;
import com.lumio.auth.api.ExtensionKeyService;
import com.lumio.auth.api.GoogleOidcProperties;
import com.lumio.auth.api.LinkedInOidcProperties;
import com.lumio.common.security.AdminAuthorizationService;

/** Session-cookie authentication with CSRF protection for the JSON API. */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties({AuthProperties.class, AuthRateLimitProperties.class})
public class SecurityConfig {

	/** Every operator-only API. A new admin endpoint must live under one of these. */
	static final String[] ADMIN_PATHS = {"/api/v1/admin/**", "/api/v1/contacts/admin", "/api/v1/contacts/admin/**"};

	/** The only path that takes a state-changing request without a CSRF token. */
	static final String ONE_CLICK_OPT_OUT = "/api/v1/opt-out/one-click";
	static final String ONE_CLICK_STOP_ALERTS = "/api/v1/job-alerts/one-click";

	/** Signed in by the extension key, never by the session. */
	static final String EXTENSION_PATH = "/api/v1/extension/**";

	@Bean
	public PasswordEncoder passwordEncoder() {
		// BCrypt at cost 11, a deliberately expensive adaptive hash; older hashes are remade at that cost on sign-in.
		return new PasswordHashing();
	}

	@Bean
	public Clock authClock() {
		return Clock.systemUTC();
	}

	@Bean
	public SecurityContextRepository securityContextRepository() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	public CsrfTokenRepository csrfTokenRepository(
			@Value("${server.servlet.session.cookie.secure:false}") boolean secureCookie) {
		CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
		// The browser client sends the masked token in X-CSRF-TOKEN; the raw token stays in the cookie.
		repository.setHeaderName("X-CSRF-TOKEN");
		repository.setCookieCustomizer(cookie -> cookie
				.httpOnly(false)
				.secure(secureCookie)
				.sameSite("Lax")
				.path("/"));
		return repository;
	}

	@Bean
	public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
		return configuration.getAuthenticationManager();
	}

	@Bean
	public CorsConfigurationSource corsConfigurationSource(AuthProperties properties) {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(properties.allowedOrigins());
		configuration.setAllowedMethods(List.of(HttpMethod.GET.name(), HttpMethod.POST.name(), HttpMethod.PUT.name(),
				HttpMethod.DELETE.name(),
				HttpMethod.OPTIONS.name()));
		configuration.setAllowedHeaders(List.of("Content-Type", "X-CSRF-TOKEN", "X-Request-Id"));
		configuration.setAllowCredentials(true);
		configuration.setMaxAge(3600L);

		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/api/v1/**", configuration);
		return source;
	}

	/** The limiter runs inside the security chain only, not a second time as a servlet filter. */
	@Bean
	public FilterRegistrationBean<AuthRateLimitFilter> rateLimitRegistration(AuthRateLimitFilter filter) {
		FilterRegistrationBean<AuthRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
		registration.setEnabled(false);
		return registration;
	}

	/**
	 * The browser extension's API: signed in by its key alone, one request at a time. The session cookie means nothing
	 * here, so no CSRF token is needed, and the key means nothing to the rest of the API. Browsers send an extension's
	 * own address as the origin; any extension may ask, but only one holding a candidate's key gets an answer.
	 */
	@Bean
	@Order(1)
	public SecurityFilterChain extensionFilterChain(HttpSecurity http, ExtensionKeyService keys,
			RestAuthenticationEntryPoint authenticationEntryPoint, RestAccessDeniedHandler accessDeniedHandler) throws Exception {
		CorsConfiguration cors = new CorsConfiguration();
		cors.setAllowedOriginPatterns(List.of("chrome-extension://*", "moz-extension://*"));
		cors.setAllowedMethods(List.of(HttpMethod.GET.name(), HttpMethod.POST.name()));
		cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
		cors.setAllowCredentials(false);
		cors.setMaxAge(3600L);
		http
				.securityMatcher(EXTENSION_PATH)
				.addFilterAfter(new ExtensionKeyFilter(keys), CorsFilter.class)
				.csrf(csrf -> csrf.disable())
				.cors(configurer -> configurer.configurationSource(request -> cors))
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.securityContext(context -> context.securityContextRepository(new RequestAttributeSecurityContextRepository()))
				.authorizeHttpRequests(requests -> requests.anyRequest().hasRole("EXTENSION"))
				.exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(authenticationEntryPoint)
						.accessDeniedHandler(accessDeniedHandler))
				.formLogin(form -> form.disable())
				.httpBasic(basic -> basic.disable())
				.logout(logout -> logout.disable())
				.requestCache(cache -> cache.disable());
		return http.build();
	}

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http,
			SecurityContextRepository securityContextRepository,
			CsrfTokenRepository csrfTokenRepository,
			CorsConfigurationSource corsConfigurationSource,
			RestAuthenticationEntryPoint authenticationEntryPoint,
			RestAccessDeniedHandler accessDeniedHandler,
			OidcAuthenticationHandler oidcHandler,
			OAuth2AuthorizationRequestResolver oidcAuthorizationRequests,
			AuthSessionService sessions,
			AuthRateLimitFilter rateLimit,
			AuthProperties authProperties,
			GoogleOidcProperties google,
			LinkedInOidcProperties linkedIn,
			AdminAuthorizationService admins) throws Exception {
		http
				// After CORS, so a browser on another origin can read a "too many requests" reply.
				.addFilterAfter(rateLimit, CorsFilter.class)
				.addFilterAfter(new SessionRevocationFilter(sessions), SecurityContextHolderFilter.class)
				.addFilterBefore(new OidcAvailabilityFilter(google, linkedIn, authProperties),
						OAuth2AuthorizationRequestRedirectFilter.class)
				// RFC 8058 one-click unsubscribe: mail providers POST without cookies or a token; the link is the proof.
				.csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository)
						.ignoringRequestMatchers(ONE_CLICK_OPT_OUT, ONE_CLICK_STOP_ALERTS))
				.cors(cors -> cors.configurationSource(corsConfigurationSource))
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
				.securityContext(context -> context.securityContextRepository(securityContextRepository))
				.authorizeHttpRequests(requests -> requests
						// An async dispatch continues a request already authorised (the outreach event stream).
						.dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
						.requestMatchers(HttpMethod.GET, "/api/v1/auth/me").authenticated()
						.requestMatchers(HttpMethod.POST, "/api/v1/auth/google/link/start",
								"/api/v1/auth/linkedin/link/start").authenticated()
						.requestMatchers("/api/v1/auth/**").permitAll()
						.requestMatchers("/oauth2/authorization/**", "/login/oauth2/code/**").permitAll()
						.requestMatchers(HttpMethod.GET, "/api/v1/health", "/api/v1/openapi",
								"/api/v1/docs", "/api/v1/docs/**", "/actuator/health", "/actuator/health/**")
						.permitAll()
						.requestMatchers("/error").permitAll()
						// Recipients of outreach email opt out without an account (signed link or emailed link).
						.requestMatchers("/api/v1/opt-out", "/api/v1/opt-out/request", ONE_CLICK_OPT_OUT).permitAll()
						// Candidates stop job alerts from the email, signed in or not.
						.requestMatchers(ONE_CLICK_STOP_ALERTS).permitAll()
						// Google returns here after Gmail consent; the state kept in the session proves the request.
						.requestMatchers(HttpMethod.GET, "/api/v1/gmail/callback").permitAll()
						// Role check in the chain, before any controller runs, for every admin path (unknown ones too).
						// Controllers still call AdminAuthorizationService.requireAdmin as a second check.
						.requestMatchers(ADMIN_PATHS).access((authentication, context) ->
								new AuthorizationDecision(isAdmin(admins, authentication.get())))
						.anyRequest().authenticated())
				.oauth2Login(oauth2 -> oauth2
						// The token client, user service and ID token decoder come from OidcClientConfig's beans.
						.authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(oidcAuthorizationRequests))
						.redirectionEndpoint(endpoint -> endpoint.baseUri("/login/oauth2/code/*"))
						.successHandler(oidcHandler)
						.failureHandler(oidcHandler))
				.exceptionHandling(exceptions -> exceptions
						.authenticationEntryPoint(authenticationEntryPoint)
						.accessDeniedHandler(accessDeniedHandler))
				.formLogin(form -> form.disable())
				.httpBasic(basic -> basic.disable())
				.logout(logout -> logout.disable())
				.requestCache(cache -> cache.disable());
		return http.build();
	}

	/** An administrator is a signed-in, allowlisted account whose address is proven. Anonymous callers get 401. */
	static boolean isAdmin(AdminAuthorizationService admins, Authentication authentication) {
		return authentication != null && authentication.isAuthenticated()
				&& !(authentication instanceof AnonymousAuthenticationToken)
				&& admins.isAdmin(authentication.getName());
	}

}
