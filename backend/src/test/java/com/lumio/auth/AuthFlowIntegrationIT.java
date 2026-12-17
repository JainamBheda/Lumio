package com.lumio.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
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
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.auth.api.GoogleOidcLinkService;
import com.lumio.auth.domain.AuthNotificationPort;
import com.lumio.auth.domain.AuthTokenHasher;
import com.lumio.auth.domain.EmailAddress;
import com.lumio.auth.domain.TokenType;
import com.lumio.auth.infrastructure.AuthUserDetailsService;
import com.lumio.auth.infrastructure.InMemoryAuthRateLimiter;
import com.lumio.common.error.ErrorCodes;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.ObjectMapper;

/** End-to-end auth behavior against the real schema, browser-style cookies, and CSRF. */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@Import(AuthFlowIntegrationIT.TestNotifications.class)
@ExtendWith(OutputCaptureExtension.class)
class AuthFlowIntegrationIT {

	private static final String PASSWORD = "StudentPass123";
	private static final String NEW_PASSWORD = "NewStudentPass456";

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

	@Autowired
	private AuthTokenHasher tokenHasher;

	@Autowired
	private RecordingAuthNotificationPort notifications;

	@Autowired
	private AuthUserDetailsService userDetails;

	@BeforeEach
	void resetState() {
		rateLimiter.clear();
		notifications.clear();
		jdbc.update("DELETE FROM users");
	}

	@Test
	void registrationSignsInAndNeverLogsOrPersistsSecrets(CapturedOutput output) throws Exception {
		String email = "new.student@example.com";

		MvcResult result = mockMvc.perform(postWithCsrf("/api/v1/auth/register", credentials(email, PASSWORD), csrf()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("authenticated"))
				.andReturn();

		mockMvc.perform(get("/api/v1/auth/me").session((MockHttpSession) result.getRequest().getSession(false)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.email").value(email));
		assertThat(result.getResponse().getContentAsString()).doesNotContain(PASSWORD);
		assertThat(output.getOut()).doesNotContain(PASSWORD);
		assertThat(jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email))
				.startsWith("$2").doesNotContain(PASSWORD);
		assertThat(jdbc.queryForObject("SELECT email_verified_at FROM users WHERE email = ?",
				OffsetDateTime.class, email)).isNull();
	}

	@Test
	void duplicateRegistrationIsRefusedWithoutSigningInOrChangingThePassword() throws Exception {
		String email = "duplicate@example.com";
		register(email);

		MvcResult second = mockMvc.perform(postWithCsrf("/api/v1/auth/register",
				credentials(email, "AnotherPass123"), csrf()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value(ErrorCodes.EMAIL_ALREADY_EXISTS))
				.andReturn();

		assertThat(second.getRequest().getSession(false)).isNull();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Integer.class, email))
				.isEqualTo(1);
		mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, PASSWORD), csrf()))
				.andExpect(status().isOk());
	}

	@Test
	void loginCreatesSessionAndLogoutInvalidatesIt() throws Exception {
		String email = "session@example.com";
		register(email);
		Csrf csrf = csrf();

		MvcResult login = mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, PASSWORD), csrf))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("authenticated"))
				.andReturn();
		MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
		assertThat(session).isNotNull();

		mockMvc.perform(get("/api/v1/auth/me").session(session))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.authenticated").value(true))
				.andExpect(jsonPath("$.email").value(email));
		mockMvc.perform(get("/api/v1/auth/me"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(ErrorCodes.UNAUTHORIZED));

		mockMvc.perform(postWithCsrf("/api/v1/auth/logout", null, csrf).session(session))
				.andExpect(status().isNoContent());
		assertThat(session.isInvalid()).isTrue();
	}

	@Test
	void googleLinkStartRequiresTheCurrentPasswordAndKeepsTheTokenServerSide(CapturedOutput output)
			throws Exception {
		String email = "google.link@example.com";
		register(email);
		Csrf csrf = csrf();
		MvcResult login = mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, PASSWORD), csrf))
				.andExpect(status().isOk())
				.andReturn();
		MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
		assertThat(session).isNotNull();

		MvcResult linkStart = mockMvc.perform(postWithCsrf("/api/v1/auth/google/link/start",
				objectMapper.writeValueAsString(Map.of("password", PASSWORD)), csrf).session(session))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.message").value("Continue with Google to finish linking your account."))
				.andReturn();

		Object rawToken = linkStart.getRequest().getSession(false)
				.getAttribute(GoogleOidcLinkService.LINK_SESSION_ATTRIBUTE);
		assertThat(rawToken).isInstanceOf(String.class).asString().hasSizeGreaterThanOrEqualTo(20);
		String storedHash = jdbc.queryForObject("SELECT token_hash FROM oidc_link_requests", String.class);
		assertThat(storedHash).isEqualTo(tokenHasher.hash((String) rawToken)).doesNotContain((String) rawToken);
		String response = linkStart.getResponse().getContentAsString();
		assertThat(response).doesNotContain((String) rawToken).doesNotContain(PASSWORD);
		assertThat(output.getOut()).doesNotContain((String) rawToken).doesNotContain(PASSWORD);
	}

	@Test
	void googleLinkStartRejectsAnIncorrectPassword(CapturedOutput output) throws Exception {
		String email = "google.link.bad@example.com";
		register(email);
		Csrf csrf = csrf();
		MvcResult login = mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, PASSWORD), csrf))
				.andExpect(status().isOk())
				.andReturn();
		MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
		assertThat(session).isNotNull();
		String wrongPassword = "WrongPassword123";

		mockMvc.perform(postWithCsrf("/api/v1/auth/google/link/start",
				objectMapper.writeValueAsString(Map.of("password", wrongPassword)), csrf).session(session))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(ErrorCodes.UNAUTHORIZED));

		assertThat(jdbc.queryForObject("SELECT count(*) FROM oidc_link_requests", Integer.class)).isZero();
		assertThat(output.getOut()).doesNotContain(wrongPassword);
	}

	@Test
	void stateChangingRequestWithoutCsrfTokenIsForbidden() throws Exception {
		Csrf csrf = csrf();
		String password = "CsrfTestPass123";

		mockMvc.perform(post("/api/v1/auth/register")
				.contentType(MediaType.APPLICATION_JSON)
				.content(credentials("csrf@example.com", password)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(ErrorCodes.FORBIDDEN))
				.andExpect(result -> assertThat(result.getResponse().getContentAsString())
						.doesNotContain(password));
		assertThat(csrf.headerToken()).isNotBlank();
	}

	@Test
	void passwordResetIsEnumerationSafeAndItsTokenIsSingleUse() throws Exception {
		String email = "reset@example.com";
		register(email);
		Csrf csrf = csrf();

		String unknownResponse = mockMvc.perform(postWithCsrf("/api/v1/auth/password-reset/request",
				emailBody("nobody@example.com"), csrf))
				.andExpect(status().isAccepted())
				.andReturn().getResponse().getContentAsString();
		String knownResponse = mockMvc.perform(postWithCsrf("/api/v1/auth/password-reset/request",
				emailBody(email), csrf))
				.andExpect(status().isAccepted())
				.andReturn().getResponse().getContentAsString();
		assertThat(unknownResponse).isEqualTo(knownResponse);

		String token = notifications.passwordResetToken(email);
		assertThat(jdbc.queryForObject("SELECT token_hash FROM auth_tokens WHERE type = 'PASSWORD_RESET'",
				String.class)).isEqualTo(tokenHasher.hash(token)).doesNotContain(token);
		mockMvc.perform(postWithCsrf("/api/v1/auth/password-reset/confirm",
				resetBody(token, NEW_PASSWORD), csrf))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("password-updated"));
		mockMvc.perform(postWithCsrf("/api/v1/auth/password-reset/confirm",
				resetBody(token, "ThirdPass123456"), csrf))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value(ErrorCodes.TOKEN_INVALID));

		mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, PASSWORD), csrf))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(ErrorCodes.UNAUTHORIZED));
		mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, NEW_PASSWORD), csrf))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("authenticated"));
	}

	@Test
	void passwordResetEndsExistingSessions() throws Exception {
		String email = "stolen@example.com";
		register(email);
		MvcResult login = mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, PASSWORD), csrf()))
				.andExpect(status().isOk()).andReturn();
		MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
		mockMvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isOk());

		mockMvc.perform(postWithCsrf("/api/v1/auth/password-reset/request", emailBody(email), csrf()))
				.andExpect(status().isAccepted());
		mockMvc.perform(postWithCsrf("/api/v1/auth/password-reset/confirm",
				resetBody(notifications.passwordResetToken(email), NEW_PASSWORD), csrf()))
				.andExpect(status().isOk());

		mockMvc.perform(get("/api/v1/auth/me").session(session)).andExpect(status().isUnauthorized());
		MvcResult again = mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, NEW_PASSWORD), csrf()))
				.andExpect(status().isOk()).andReturn();
		mockMvc.perform(get("/api/v1/auth/me").session((MockHttpSession) again.getRequest().getSession(false)))
				.andExpect(status().isOk());
	}

	@Test
	void loginFailuresAreRateLimited() throws Exception {
		Csrf csrf = csrf();
		for (int attempt = 0; attempt < 5; attempt++) {
			mockMvc.perform(postWithCsrf("/api/v1/auth/login",
					credentials("unknown@example.com", PASSWORD), csrf))
					.andExpect(status().isUnauthorized());
		}

		mockMvc.perform(postWithCsrf("/api/v1/auth/login",
				credentials("unknown@example.com", PASSWORD), csrf)
				.header("Origin", "http://localhost:3000"))
				.andExpect(status().isTooManyRequests())
				// Without this header a browser reports a network failure instead of the limit.
				.andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
				.andExpect(header().string("Retry-After", org.hamcrest.Matchers.matchesPattern("\\d+")))
				.andExpect(jsonPath("$.code").value(ErrorCodes.RATE_LIMITED));
	}

	@Test
	void unknownEmailAndWrongPasswordShareTheSameGenericFailure() throws Exception {
		String email = "generic@example.com";
		register(email);
		Csrf csrf = csrf();

		String unknown = failureDetail(mockMvc.perform(postWithCsrf("/api/v1/auth/login",
				credentials("missing@example.com", PASSWORD), csrf)).andReturn());
		String wrongPassword = failureDetail(mockMvc.perform(postWithCsrf("/api/v1/auth/login",
				credentials(email, "WrongPass12345"), csrf)).andReturn());

		assertThat(unknown).isEqualTo(wrongPassword);
		assertThat(unknown).doesNotContain(email).doesNotContain(PASSWORD);
	}

	@Test
	void signingInRemakesAPasswordHashStoredAtAnotherCost() throws Exception {
		String email = "older-hash@example.com";
		register(email);
		assertThat(storedHash(email)).startsWith("$2a$11$");
		String older = new BCryptPasswordEncoder(12).encode(PASSWORD);
		jdbc.update("UPDATE users SET password_hash = ? WHERE email = ?", older, email);

		mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, PASSWORD), csrf()))
				.andExpect(status().isOk());
		String remade = storedHash(email);
		assertThat(remade).startsWith("$2a$11$").isNotEqualTo(older);

		// The remade hash signs in and is kept; a wrong password changes nothing.
		mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, PASSWORD), csrf()))
				.andExpect(status().isOk());
		mockMvc.perform(postWithCsrf("/api/v1/auth/login", credentials(email, "WrongPass12345"), csrf()))
				.andExpect(status().isUnauthorized());
		assertThat(storedHash(email)).isEqualTo(remade);
	}

	@Test
	void aRemadeHashNeverReplacesAPasswordChangedMeanwhile() {
		String email = "changed-meanwhile@example.com";
		String checked = new BCryptPasswordEncoder(12).encode(PASSWORD);
		String changed = new BCryptPasswordEncoder(11).encode(NEW_PASSWORD);
		jdbc.update("INSERT INTO users (id, email, password_hash) VALUES (gen_random_uuid(), ?, ?)", email, changed);

		userDetails.updatePassword(User.withUsername(email).password(checked).roles("USER").build(),
				new BCryptPasswordEncoder(11).encode(PASSWORD));

		assertThat(storedHash(email)).isEqualTo(changed);
	}

	private String storedHash(String email) {
		return jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email);
	}

	private void register(String email) throws Exception {
		mockMvc.perform(postWithCsrf("/api/v1/auth/register", credentials(email, PASSWORD), csrf()))
				.andExpect(status().isCreated());
	}

	private Csrf csrf() throws Exception {
		MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf"))
				.andExpect(status().isOk())
				.andReturn();
		Map<?, ?> payload = objectMapper.readValue(result.getResponse().getContentAsString(), Map.class);
		String headerToken = (String) payload.get("token");
		Cookie rawCookie = result.getResponse().getCookie("XSRF-TOKEN");
		assertThat(headerToken).isNotBlank();
		assertThat(rawCookie).isNotNull();
		return new Csrf(headerToken, new Cookie(rawCookie.getName(), rawCookie.getValue()));
	}

	private MockHttpServletRequestBuilder postWithCsrf(String path, String body, Csrf csrf) {
		MockHttpServletRequestBuilder request = post(path)
				.contentType(MediaType.APPLICATION_JSON)
				.cookie(csrf.cookie())
				.header("X-CSRF-TOKEN", csrf.headerToken());
		return body == null ? request : request.content(body);
	}

	private String credentials(String email, String password) throws Exception {
		return objectMapper.writeValueAsString(Map.of("email", email, "password", password));
	}

	private String emailBody(String email) throws Exception {
		return objectMapper.writeValueAsString(Map.of("email", email));
	}

	private String resetBody(String token, String password) throws Exception {
		return objectMapper.writeValueAsString(Map.of("token", token, "password", password));
	}

	private String failureDetail(MvcResult result) throws Exception {
		assertThat(result.getResponse().getStatus()).isEqualTo(401);
		Map<?, ?> payload = objectMapper.readValue(result.getResponse().getContentAsString(), Map.class);
		return String.valueOf(payload.get("detail"));
	}

	/** Masked token for the request header plus the raw token kept in the browser cookie. */
	private record Csrf(String headerToken, Cookie cookie) {
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class TestNotifications {

		@Bean
		@Primary
		RecordingAuthNotificationPort recordingAuthNotificationPort() {
			return new RecordingAuthNotificationPort();
		}

	}

	static final class RecordingAuthNotificationPort implements AuthNotificationPort {

		private final Map<String, String> tokens = new ConcurrentHashMap<>();

		@Override
		public void sendPasswordReset(String email, String rawToken) {
			tokens.put(key(TokenType.PASSWORD_RESET, email), rawToken);
		}

		String passwordResetToken(String email) {
			return tokens.get(key(TokenType.PASSWORD_RESET, email));
		}

		void clear() {
			tokens.clear();
		}

		private static String key(TokenType type, String email) {
			return type.name() + "|" + EmailAddress.normalize(email);
		}

	}

}
