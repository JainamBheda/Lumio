package com.lumio.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.auth.infrastructure.InMemoryAuthRateLimiter;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.ObjectMapper;

/**
 * The whole LinkedIn sign-in through the real security chain, against a stand-in for LinkedIn that behaves as LinkedIn
 * does: it refuses a PKCE verifier and Basic client authentication, returns no nonce and no {@code token_type}, and
 * writes {@code email_verified} as text.
 */
@SpringBootTest(properties = {
		"lumio.auth.linkedin.client-id=linkedin-client-id",
		"lumio.auth.linkedin.client-secret=linkedin-client-secret",
		"lumio.auth.linkedin.redirect-uri=http://localhost:8080/login/oauth2/code/linkedin",
		"lumio.admin-emails=operator@example.com"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@Import(LinkedInSignInIT.StandInEndpoints.class)
@ExtendWith(OutputCaptureExtension.class)
class LinkedInSignInIT {

	private static final String START = "/oauth2/authorization/linkedin";
	private static final String CALLBACK = "/login/oauth2/code/linkedin";
	private static final String APP = "http://localhost:3000";
	private static final String PASSWORD = "StudentPass123";
	private static final StandInLinkedIn LINKEDIN = new StandInLinkedIn();

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private InMemoryAuthRateLimiter rateLimiter;

	@BeforeEach
	void resetState() {
		rateLimiter.clear();
		jdbc.update("DELETE FROM users");
		LINKEDIN.reset();
	}

	@Test
	void aNewMemberGetsAnAccountAndASession(CapturedOutput output) throws Exception {
		String email = "new.member@example.com";
		LINKEDIN.member("member-1", email, "true");
		MockHttpSession before = new MockHttpSession();

		MockHttpSession session = sessionAfter(signIn(before).andExpect(redirectedUrl(APP + "/jobs")));

		// Signing in replaces the session, so an identifier planted beforehand is worth nothing.
		assertThat(before.isInvalid()).isTrue();

		mockMvc.perform(get("/api/v1/auth/me").session(session))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.email").value(email));
		assertThat(jdbc.queryForMap("SELECT u.password_hash, u.email_verified_at, i.provider, i.subject FROM users u "
				+ "JOIN external_identities i ON i.user_id = u.id WHERE u.email = ?", email))
				.containsEntry("provider", "linkedin").containsEntry("subject", "member-1")
				.containsEntry("password_hash", null).containsEntry("email_verified_at", null);
		Map<String, String> tokenRequest = LINKEDIN.tokenRequests.getFirst();
		assertThat(tokenRequest).containsEntry("grant_type", "authorization_code").containsEntry("code", "the-code")
				.containsEntry("client_id", "linkedin-client-id")
				.containsEntry("redirect_uri", "http://localhost:8080/login/oauth2/code/linkedin");
		// The ID token already had the email, so LinkedIn is not asked for the member's details again.
		assertThat(LINKEDIN.userInfoRequests).isEmpty();
		assertThat(output.getAll()).doesNotContain(email, "linkedin-client-secret", "stand-in-access-token");
	}

	@Test
	void signingInAgainUsesTheSameAccountEvenAfterTheLinkedInEmailChanges() throws Exception {
		LINKEDIN.member("member-1", "first@example.com", "true");
		signIn(new MockHttpSession()).andExpect(redirectedUrl(APP + "/jobs"));
		LINKEDIN.member("member-1", "second@example.com", "true");

		MockHttpSession session = sessionAfter(signIn(new MockHttpSession())
				.andExpect(redirectedUrl(APP + "/jobs")));

		assertThat(users()).isEqualTo(1);
		mockMvc.perform(get("/api/v1/auth/me").session(session))
				.andExpect(jsonPath("$.email").value("first@example.com"));
	}

	@Test
	void aRegisteredEmailNeedsThePasswordOnceAndThenLinkedInWorks() throws Exception {
		String email = "registered@example.com";
		Csrf csrf = csrf();
		mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).cookie(csrf.cookie())
				.header("X-CSRF-TOKEN", csrf.headerToken())
				.content(objectMapper.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
				.andExpect(status().isCreated());
		LINKEDIN.member("member-2", email, "true");
		MockHttpSession stranger = new MockHttpSession();

		signIn(stranger).andExpect(redirectedUrl(APP + "/login?oidc=link-required&provider=linkedin"));
		mockMvc.perform(get("/api/v1/auth/me").session(stranger)).andExpect(status().isUnauthorized());
		assertThat(identities()).isZero();

		MvcResult login = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.cookie(csrf.cookie()).header("X-CSRF-TOKEN", csrf.headerToken())
				.content(objectMapper.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
				.andExpect(status().isOk()).andReturn();
		MockHttpSession owner = (MockHttpSession) login.getRequest().getSession(false);
		startLink(owner, csrf, PASSWORD).andExpect(status().isAccepted())
				.andExpect(jsonPath("$.message").value("Continue with LinkedIn to finish linking your account."));
		signIn(owner).andExpect(redirectedUrl(APP + "/settings?oidc=linked&provider=linkedin"));
		assertThat(identities()).isEqualTo(1);

		signIn(new MockHttpSession()).andExpect(redirectedUrl(APP + "/jobs"));
		assertThat(users()).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT password_hash FROM users", String.class)).isNotBlank();
	}

	@Test
	void linkingNeedsASessionAndTheCurrentPassword() throws Exception {
		Csrf csrf = csrf();
		startLink(new MockHttpSession(), csrf, PASSWORD).andExpect(status().isUnauthorized());

		// An account made with LinkedIn has no password to confirm with.
		LINKEDIN.member("member-3", "linker@example.com", "true");
		MockHttpSession session = sessionAfter(signIn(new MockHttpSession()));
		mockMvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isOk());
		startLink(session, csrf, PASSWORD).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value("The email or password is incorrect."));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM oidc_link_requests", Integer.class)).isZero();
	}

	@Test
	void anAdminAddressFromLinkedInAloneIsNotAnAdmin() throws Exception {
		LINKEDIN.member("member-4", "operator@example.com", "true");

		MockHttpSession session = sessionAfter(signIn(new MockHttpSession())
				.andExpect(redirectedUrl(APP + "/jobs")));

		mockMvc.perform(get("/api/v1/auth/me").session(session)).andExpect(jsonPath("$.admin").value(false));
		mockMvc.perform(get("/api/v1/admin/anything").session(session)).andExpect(status().isForbidden());
	}

	@Test
	void anUnverifiedOrMissingEmailCreatesNothing() throws Exception {
		LINKEDIN.member("member-5", "unverified@example.com", "false");
		signIn(new MockHttpSession()).andExpect(redirectedUrl(APP + "/login?oidc=failed&provider=linkedin"));

		LINKEDIN.member("member-5", null, null);
		signIn(new MockHttpSession()).andExpect(redirectedUrl(APP + "/login?oidc=failed&provider=linkedin"));
		assertThat(LINKEDIN.userInfoRequests).hasSize(1);
		assertThat(users()).isZero();
	}

	@Test
	void anEmailMissingFromTheIdTokenIsReadFromUserInfo() throws Exception {
		LINKEDIN.member("member-6", null, null);
		LINKEDIN.userInfo = Map.of("sub", "member-6", "email", "userinfo@example.com", "email_verified", true);

		signIn(new MockHttpSession()).andExpect(redirectedUrl(APP + "/jobs"));

		assertThat(LINKEDIN.userInfoRequests).containsExactly("Bearer stand-in-access-token");
		assertThat(jdbc.queryForObject("SELECT email FROM users", String.class)).isEqualTo("userinfo@example.com");
	}

	@Test
	void cancellingAtLinkedInReturnsToSignIn() throws Exception {
		MockHttpSession session = new MockHttpSession();
		String state = start(session);

		mockMvc.perform(get(CALLBACK).param("error", "user_cancelled_login")
				.param("error_description", "The user cancelled").param("state", state).session(session))
				.andExpect(redirectedUrl(APP + "/login?oidc=failed&provider=linkedin"));

		assertThat(LINKEDIN.tokenRequests).isEmpty();
	}

	@Test
	void aCallbackWithAnotherStateIsRefusedBeforeTheCodeIsUsed() throws Exception {
		LINKEDIN.member("member-7", "victim@example.com", "true");
		MockHttpSession session = new MockHttpSession();
		start(session);

		mockMvc.perform(get(CALLBACK).param("code", "attacker-code").param("state", "attacker-state").session(session))
				.andExpect(redirectedUrl(APP + "/login?oidc=failed&provider=linkedin"));

		assertThat(LINKEDIN.tokenRequests).isEmpty();
		assertThat(users()).isZero();
	}

	@Test
	void aTokenForAnotherAppOrSignedByAnotherKeyIsRefused() throws Exception {
		LINKEDIN.member("member-8", "forged@example.com", "true");
		LINKEDIN.audience = "another-app";
		signIn(new MockHttpSession()).andExpect(redirectedUrl(APP + "/login?oidc=failed&provider=linkedin"));

		LINKEDIN.audience = "linkedin-client-id";
		LINKEDIN.signingKey = StandInLinkedIn.newKey("stand-in-key");
		signIn(new MockHttpSession()).andExpect(redirectedUrl(APP + "/login?oidc=failed&provider=linkedin"));
		assertThat(users()).isZero();
	}

	private ResultActions signIn(MockHttpSession session) throws Exception {
		String state = start(session);
		return mockMvc.perform(get(CALLBACK).param("code", "the-code").param("state", state).session(session));
	}

	private static MockHttpSession sessionAfter(ResultActions signedIn) {
		return (MockHttpSession) signedIn.andReturn().getRequest().getSession(false);
	}

	/** Starts at the app's own link and returns the state LinkedIn would send back. */
	private String start(MockHttpSession session) throws Exception {
		String location = mockMvc.perform(get(START).session(session))
				.andExpect(status().is3xxRedirection())
				.andReturn().getResponse().getRedirectedUrl();
		assertThat(location).startsWith("https://www.linkedin.com/oauth/v2/authorization?")
				.contains("client_id=linkedin-client-id", "response_type=code")
				.doesNotContain("nonce", "code_challenge", "profile");
		return URLDecoder.decode(UriComponentsBuilder.fromUriString(location).build().getQueryParams().getFirst("state"),
				StandardCharsets.UTF_8);
	}

	private ResultActions startLink(MockHttpSession session, Csrf csrf, String password) throws Exception {
		return mockMvc.perform(post("/api/v1/auth/linkedin/link/start").session(session)
				.contentType(MediaType.APPLICATION_JSON).cookie(csrf.cookie())
				.header("X-CSRF-TOKEN", csrf.headerToken())
				.content(objectMapper.writeValueAsString(Map.of("password", password))));
	}

	private Csrf csrf() throws Exception {
		MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn();
		Map<?, ?> payload = objectMapper.readValue(result.getResponse().getContentAsString(), Map.class);
		return new Csrf((String) payload.get("token"),
				new Cookie("XSRF-TOKEN", result.getResponse().getCookie("XSRF-TOKEN").getValue()));
	}

	private int users() {
		return jdbc.queryForObject("SELECT count(*) FROM users", Integer.class);
	}

	private int identities() {
		return jdbc.queryForObject("SELECT count(*) FROM external_identities", Integer.class);
	}

	private record Csrf(String headerToken, Cookie cookie) {
	}

	/** The app's own LinkedIn registration, with the server-to-server addresses pointed at the stand-in. */
	@TestConfiguration(proxyBeanMethods = false)
	static class StandInEndpoints {

		@Bean
		@Primary
		ClientRegistrationRepository standInRegistrations(
				@Qualifier("oidcClientRegistrationRepository") ClientRegistrationRepository real) {
			return new InMemoryClientRegistrationRepository(real.findByRegistrationId("google"),
					ClientRegistration.withClientRegistration(real.findByRegistrationId("linkedin"))
							.tokenUri(LINKEDIN.address("/token"))
							.jwkSetUri(LINKEDIN.address("/jwks"))
							.userInfoUri(LINKEDIN.address("/userinfo"))
							.build());
		}

	}

	private static final class StandInLinkedIn {

		final List<Map<String, String>> tokenRequests = new CopyOnWriteArrayList<>();
		final List<String> userInfoRequests = new CopyOnWriteArrayList<>();
		volatile Map<String, Object> userInfo;
		volatile String audience;
		volatile RSAKey signingKey;

		private final RSAKey publishedKey = newKey("stand-in-key");
		private final HttpServer server;
		private volatile JWTClaimsSet.Builder claims;

		StandInLinkedIn() {
			try {
				server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			}
			catch (IOException exception) {
				throw new IllegalStateException(exception);
			}
			server.createContext("/token", this::token);
			server.createContext("/jwks", exchange -> respond(exchange, 200,
					"{\"keys\":[" + publishedKey.toPublicJWK().toJSONString() + "]}"));
			server.createContext("/userinfo", exchange -> {
				userInfoRequests.add(exchange.getRequestHeaders().getFirst("Authorization"));
				respond(exchange, 200, new ObjectMapper().writeValueAsString(userInfo));
			});
			server.start();
			reset();
		}

		String address(String path) {
			return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + path;
		}

		void reset() {
			tokenRequests.clear();
			userInfoRequests.clear();
			audience = "linkedin-client-id";
			signingKey = publishedKey;
		}

		void member(String subject, String email, String emailVerified) {
			claims = new JWTClaimsSet.Builder().issuer("https://www.linkedin.com/oauth").subject(subject);
			if (email != null) {
				claims.claim("email", email).claim("email_verified", emailVerified);
			}
			userInfo = Map.of("sub", subject);
		}

		private void token(HttpExchange exchange) throws IOException {
			Map<String, String> form = new HashMap<>();
			for (String pair : new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).split("&")) {
				String[] parts = pair.split("=", 2);
				form.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
			}
			tokenRequests.add(form);
			if (form.containsKey("code_verifier") || exchange.getRequestHeaders().containsKey("Authorization")
					|| !"linkedin-client-secret".equals(form.get("client_secret"))) {
				respond(exchange, 401, "{\"error\":\"invalid_client\",\"error_description\":\"Client authentication failed\"}");
				return;
			}
			respond(exchange, 200, "{\"access_token\":\"stand-in-access-token\",\"expires_in\":5183999,"
					+ "\"scope\":\"email,openid\",\"id_token\":\"" + idToken() + "\"}");
		}

		private String idToken() {
			Instant now = Instant.now();
			SignedJWT jwt = new SignedJWT(
					new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
					claims.audience(audience).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(3600)))
							.build());
			try {
				jwt.sign(new RSASSASigner(signingKey));
			}
			catch (JOSEException exception) {
				throw new IllegalStateException(exception);
			}
			return jwt.serialize();
		}

		static RSAKey newKey(String keyId) {
			try {
				return new RSAKeyGenerator(2048).keyID(keyId).generate();
			}
			catch (JOSEException exception) {
				throw new IllegalStateException(exception);
			}
		}

		private static void respond(HttpExchange exchange, int status, String json) throws IOException {
			byte[] body = json.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, body.length);
			try (var out = exchange.getResponseBody()) {
				out.write(body);
			}
		}

	}

}
