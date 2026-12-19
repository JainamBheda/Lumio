package com.lumio.gmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.auth.api.AccountDataService;
import com.lumio.common.error.ApiException;
import com.lumio.common.privacy.EmailHash;
import com.lumio.common.tasks.TaskWorker;
import com.lumio.contacts.api.SuppressionService;
import com.lumio.gmail.domain.GmailGrant;
import com.lumio.outreach.api.EmailSendService;
import com.lumio.outreach.api.FollowUpService;
import com.lumio.outreach.api.OutreachDraftService;
import com.lumio.outreach.api.OutreachRequests.SendRequest;
import com.lumio.outreach.api.OutreachResponses;
import com.lumio.resume.infrastructure.ResumeStorageRegistry;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Connecting Gmail and sending through it, end to end against PostgreSQL. Google's token, revocation and Gmail send
 * endpoints are a local stub; every name and address is made up, on reserved .example domains.
 */
@SpringBootTest(properties = {"lumio.gmail.enabled=true", "lumio.auth.google.client-id=it-client",
		"lumio.auth.google.client-secret=it-secret", "lumio.gmail.authorization-uri=https://accounts.google.example/auth",
		"lumio.contacts.opt-out-secret=gmail-send-it-secret-0123456789abcdef", "lumio.public-api-url=https://api.lumio.example",
		"lumio.auth.base-url=https://app.lumio.example", "lumio.outreach.sending.min-spacing-seconds=0",
		"lumio.outreach.sending.max-spacing-seconds=0", "lumio.outreach.sending.daily-limit=3"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class GmailSendIT {

	private static final String KEY = key();
	private static final JsonMapper JSON = new JsonMapper();
	private static final Google GOOGLE = new Google();

	private static final String CV_NAME = "Asha Rao \u2013 CV.pdf";
	private static final byte[] CV = "%PDF-1.7 a made-up CV".getBytes(StandardCharsets.UTF_8);

	@TempDir
	static Path CVS;

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@DynamicPropertySource
	static void google(DynamicPropertyRegistry registry) {
		String base = "http://127.0.0.1:" + GOOGLE.server.getAddress().getPort();
		registry.add("lumio.gmail.token-uri", () -> base + "/token");
		registry.add("lumio.gmail.revoke-uri", () -> base + "/revoke");
		registry.add("lumio.gmail.send-uri", () -> base + "/send");
		registry.add("lumio.gmail.token-encryption-key", () -> KEY);
		registry.add("lumio.resume.storage.local-root", () -> CVS.toString());
	}

	@AfterAll
	static void stop() {
		GOOGLE.server.stop(0);
	}

	@MockitoBean
	private JavaMailSender mailSender;

	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private TaskWorker worker;
	@Autowired private EmailSendService sends;
	@Autowired private OutreachDraftService drafts;
	@Autowired private FollowUpService followUps;
	@Autowired private SuppressionService suppression;
	@Autowired private AccountDataService accounts;
	@Autowired private ResumeStorageRegistry storage;

	private String email;
	private UUID owner;
	private UUID company;
	private UUID source;

	@BeforeEach
	void candidate() throws IOException {
		jdbc.execute("TRUNCATE background_tasks, email_sends, email_send_queues, gmail_connections, outreach_drafts, "
				+ "suppression_list, job_source_references, jobs, job_sources, companies, users CASCADE");
		GOOGLE.reset();
		email = "candidate-" + UUID.randomUUID() + "@example.com";
		owner = account(email);
		cv(CV_NAME, CV);
		company = UUID.randomUUID();
		jdbc.update("INSERT INTO companies (id, name, normalized_name) VALUES (?, 'Northwind Labs', ?)", company,
				"northwind labs " + company);
		source = UUID.randomUUID();
		jdbc.update("INSERT INTO job_sources (id, company_id, provider, board_id, enabled) VALUES (?, ?, 'LEVER', ?, false)",
				source, company, "it-" + source);
	}

	@Test
	void connectingAsksForSendOnlyWithPkceAndKeepsTheTokensSealed() throws Exception {
		MockHttpSession session = new MockHttpSession();
		Map<String, String> query = startConnect(session);

		assertThat(query).containsEntry("scope", "openid email " + GmailGrant.SEND_SCOPE)
				.containsEntry("client_id", "it-client").containsEntry("access_type", "offline")
				.containsEntry("prompt", "consent").containsEntry("code_challenge_method", "S256")
				.containsEntry("redirect_uri", "http://localhost:8080/api/v1/gmail/callback")
				.doesNotContainKey("include_granted_scopes").doesNotContainKey("login_hint");

		mockMvc.perform(get("/api/v1/gmail/callback").param("code", "good-code").param("state", query.get("state"))
						.session(session).with(user(email)))
				.andExpect(status().isFound())
				.andExpect(header().string("Location", "https://app.lumio.example/settings?gmail=connected#inbox"));

		assertThat(GOOGLE.verifierMatched).as("the code exchange sent the PKCE verifier").isTrue();
		Map<String, Object> row = jdbc.queryForMap("SELECT * FROM gmail_connections WHERE user_id = ?", owner);
		assertThat(row.get("gmail_address")).isEqualTo("asha.rao@mail.example");
		assertThat((String) row.get("refresh_token_enc")).startsWith("gt1.").doesNotContain("1//refresh");
		assertThat((String) row.get("access_token_enc")).startsWith("gt1.").doesNotContain("ya29");
		mockMvc.perform(get("/api/v1/gmail").with(user(email)))
				.andExpect(jsonPath("$.available").value(true)).andExpect(jsonPath("$.connected").value(true))
				.andExpect(jsonPath("$.address").value("asha.rao@mail.example"));
		// The export says which account is connected, never its tokens.
		String export = JSON.writeValueAsString(accounts.export(email));
		assertThat(export).contains("asha.rao@mail.example").doesNotContain("gt1.").doesNotContain("1//refresh");

		// The state is single use, and a callback without the session that started it changes nothing.
		mockMvc.perform(get("/api/v1/gmail/callback").param("code", "good-code").param("state", query.get("state"))
						.session(session).with(user(email)))
				.andExpect(header().string("Location", "https://app.lumio.example/settings?gmail=expired#inbox"));
		mockMvc.perform(get("/api/v1/gmail/callback").param("code", "good-code").param("state", "forged"))
				.andExpect(header().string("Location", "https://app.lumio.example/settings?gmail=expired#inbox"));
		assertThat(GOOGLE.exchanges.get()).isEqualTo(1);
	}

	@Test
	void aGrantWithAnyOtherScopeOrWithoutSendIsRefusedAndRevoked() throws Exception {
		GOOGLE.scope = "openid email " + GmailGrant.SEND_SCOPE + " https://www.googleapis.com/auth/gmail.readonly";
		assertThat(connect()).endsWith("gmail=extra-scope#inbox");
		assertThat(GOOGLE.revoked).containsExactly("1//refresh-1");

		GOOGLE.scope = "openid email";
		assertThat(connect()).endsWith("gmail=missing-scope#inbox");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM gmail_connections", Integer.class)).isZero();

		MockHttpSession session = new MockHttpSession();
		Map<String, String> query = startConnect(session);
		mockMvc.perform(get("/api/v1/gmail/callback").param("error", "access_denied").param("state", query.get("state"))
						.session(session).with(user(email)))
				.andExpect(header().string("Location", "https://app.lumio.example/settings?gmail=denied#inbox"));

		GOOGLE.scope = "openid email " + GmailGrant.SEND_SCOPE;
		GOOGLE.emailVerified = false;
		assertThat(connect()).endsWith("gmail=failed#inbox");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM gmail_connections", Integer.class)).isZero();
	}

	@Test
	void sendsOnlyTheEmailsTheCandidateChoseOneAtATimeWithAnOptOutHeader() throws Exception {
		assertThat(connect()).endsWith("gmail=connected#inbox");
		UUID first = readyDraft("Backend Engineer", "talent@northwind.example");
		UUID second = readyDraft("Data Engineer", "careers@brightpath.example");
		UUID untouched = readyDraft("Platform Engineer", "jobs@quiet.example");

		mockMvc.perform(post("/api/v1/outreach/sends").with(user(email)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"draftIds\":[\"" + first + "\",\"" + second + "\",\"" + UUID.randomUUID() + "\"]}"))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.queued.length()").value(2))
				.andExpect(jsonPath("$.skipped[0].reason").value("NOT_READY"))
				.andExpect(jsonPath("$.queue.queued").value(2));
		assertThat(draft(first).status()).isEqualTo("SENDING");
		assertThat(draft(first).group()).isEqualTo("IN_PROGRESS");
		assertThat(GOOGLE.sent).isEmpty();

		worker.drain();

		assertThat(GOOGLE.sent).hasSize(2);
		assertThat(GOOGLE.authorizations).containsOnly("Bearer ya29.access-1");
		MimeMessage message = mime(GOOGLE.sent.getFirst());
		assertThat(message.getAllRecipients()[0].toString()).isEqualTo("talent@northwind.example");
		assertThat(message.getFrom()[0].toString()).contains("asha.rao@mail.example").contains("Asha Rao");
		assertThat(message.getSubject()).isEqualTo("About the Backend Engineer role");
		String unsubscribe = message.getHeader("List-Unsubscribe", null);
		assertThat(unsubscribe).startsWith("<https://api.lumio.example/api/v1/opt-out/one-click?t=o1.");
		assertThat(message.getHeader("List-Unsubscribe-Post", null)).isEqualTo("List-Unsubscribe=One-Click");
		assertThat(new String(GOOGLE.sent.getFirst(), StandardCharsets.UTF_8)).contains("https://app.lumio.example/opt-out?t=o1.");

		OutreachResponses.Draft sent = draft(first);
		assertThat(sent.status()).isEqualTo("SENT");
		assertThat(sent.sentVia()).isEqualTo("GMAIL");
		assertThat(sent.group()).isEqualTo("SENT");
		assertThat(draft(untouched).status()).as("never chosen, never sent").isEqualTo("READY");
		assertThat(jdbc.queryForList("SELECT gmail_message_id FROM email_sends WHERE user_id = ? AND status = 'SENT'",
				String.class, owner)).containsExactlyInAnyOrder("msg-1", "msg-2");
		mockMvc.perform(get("/api/v1/outreach/sends").with(user(email)))
				.andExpect(jsonPath("$.gmail").value("CONNECTED")).andExpect(jsonPath("$.sentToday").value(2))
				.andExpect(jsonPath("$.queued").value(0)).andExpect(jsonPath("$.paused").value(false));

		// The one-click address in the header stops all email to the recipient, without cookies or a CSRF token.
		String oneClick = unsubscribe.substring(1, unsubscribe.length() - 1).replace("https://api.lumio.example", "");
		mockMvc.perform(post(oneClick).contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click"))
				.andExpect(status().isOk());
		assertThat(suppression.suppressed("talent@northwind.example")).isTrue();
		mockMvc.perform(get(oneClick)).andExpect(status().isSeeOther())
				.andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("https://app.lumio.example/opt-out?t=o1.")));
		mockMvc.perform(post("/api/v1/opt-out/one-click").param("t", "o1.forged.token")).andExpect(status().isBadRequest());
		// Everything else still needs a CSRF token.
		mockMvc.perform(post("/api/v1/outreach/sends").with(user(email)).contentType(MediaType.APPLICATION_JSON)
				.content("{\"draftIds\":[\"" + untouched + "\"]}")).andExpect(status().isForbidden());
	}

	@Test
	void theCvGoesWithAnEmailUnlessTurnedOffAndASentEmailIsTrackedAsApplied() throws Exception {
		connect();
		UUID with = readyDraft("Backend Engineer", "talent@northwind.example");
		UUID without = readyDraft("Data Engineer", "careers@brightpath.example");
		UUID later = readyDraft("Platform Engineer", "jobs@quiet.example");
		track(without, "SAVED");
		track(later, "INTERVIEW");
		mockMvc.perform(put("/api/v1/outreach/drafts/" + without + "/cv").with(user(email)).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"attach\":false}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.attachCv").value(false));
		mockMvc.perform(put("/api/v1/outreach/drafts/" + with + "/cv").with(user(email)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
		assertThat(draft(with).attachCv()).isTrue();
		assertThat(sends.state(email).cv()).isEqualTo(new OutreachResponses.Cv(CV_NAME, false));

		sends.send(email, new SendRequest(List.of(with, without, later)));
		assertThat(stage(with)).as("not applied until it goes out").isNull();
		worker.drain();

		MimeMultipart mixed = (MimeMultipart) mime(GOOGLE.sent.get(0)).getContent();
		assertThat(mixed.getContentType()).startsWith("multipart/mixed");
		assertThat(mixed.getBodyPart(1).getFileName()).isEqualTo(CV_NAME);
		assertThat(mixed.getBodyPart(1).getInputStream().readAllBytes()).isEqualTo(CV);
		assertThat(draft(with).cvFilename()).isEqualTo(CV_NAME);
		assertThat(mime(GOOGLE.sent.get(1)).getContentType()).startsWith("multipart/alternative");
		assertThat(draft(without).cvFilename()).isNull();

		assertThat(stage(with)).isEqualTo("APPLIED");
		assertThat(stage(without)).isEqualTo("APPLIED");
		assertThat(stage(later)).as("a later stage is never moved back").isEqualTo("INTERVIEW");
		assertThat(draft(later).followUpFrom()).as("nothing to chase once there's an interview").isNull();
		assertThat(draft(with).followUpFrom()).isAfter(Instant.now().plus(Duration.ofDays(4)));
	}

	@Test
	void anEmailIsHeldBackRatherThanSentWithoutTheCvOrWithAnotherOne() throws Exception {
		connect();
		UUID id = readyDraft("Backend Engineer", "talent@northwind.example");
		jdbc.update("UPDATE resumes SET file_size = 3000000 WHERE user_id = ?", owner);
		assertThat(sends.state(email).cv().tooLarge()).isTrue();
		assertThat(sends.send(email, new SendRequest(List.of(id))).skipped())
				.extracting(OutreachResponses.SendSkipped::reason).containsExactly("CV_TOO_LARGE");
		jdbc.update("DELETE FROM resumes WHERE user_id = ?", owner);
		assertThat(sends.state(email).cv()).isNull();
		assertThat(sends.send(email, new SendRequest(List.of(id))).skipped())
				.extracting(OutreachResponses.SendSkipped::reason).containsExactly("CV_MISSING");
		assertThat(draft(id).status()).isEqualTo("READY");

		// The CV is replaced while the email waits: the candidate approved the other file.
		cv(CV_NAME, CV);
		sends.send(email, new SendRequest(List.of(id)));
		cv("Newer CV.pdf", CV);
		worker.drain();
		assertThat(GOOGLE.sent).isEmpty();
		assertThat(draft(id).status()).isEqualTo("READY");
		assertThat(draft(id).errorCode()).isEqualTo("CV_CHANGED");

		// The file can't be read: nothing goes out, and the queue waits for the candidate.
		String key = jdbc.queryForObject("SELECT object_key FROM resumes WHERE user_id = ?", String.class, owner);
		storage.current().delete(key);
		sends.send(email, new SendRequest(List.of(id)));
		worker.drain();
		assertThat(GOOGLE.sent).isEmpty();
		assertThat(draft(id).status()).isEqualTo("SENDING");
		assertThat(sends.state(email).pauseCode()).isEqualTo("CV_UNREADABLE");
		assertThat(sends.state(email).sentToday()).isZero();
		storage.current().put(key, CV, "application/pdf");
		sends.resume(email);
		worker.drain();
		assertThat(GOOGLE.sent).hasSize(1);
		assertThat(draft(id).cvFilename()).isEqualTo("Newer CV.pdf");
	}

	@Test
	void aFollowUpGoesInTheSameConversationOnlyAfterAWaitAndAClick() throws Exception {
		connect();
		UUID first = readyDraft("Backend Engineer", "talent@northwind.example");
		sends.send(email, new SendRequest(List.of(first)));
		worker.drain();
		String path = "/api/v1/outreach/drafts/" + first;
		mockMvc.perform(post(path + "/follow-up").with(user(email)).with(csrf())).andExpect(status().isConflict())
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("too soon")));
		aWeekPasses();

		String body = mockMvc.perform(post(path + "/follow-up").with(user(email)).with(csrf())).andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("READY")).andExpect(jsonPath("$.followUpTo").value(first.toString()))
				.andExpect(jsonPath("$.followUpNumber").value(1)).andExpect(jsonPath("$.attachCv").value(false))
				.andExpect(jsonPath("$.subject").value("Re: About the Backend Engineer role"))
				.andExpect(jsonPath("$.content").value(org.hamcrest.Matchers.containsString("I wrote to you on")))
				.andExpect(jsonPath("$.recipient.email").value("talent@northwind.example"))
				.andReturn().getResponse().getContentAsString();
		UUID followUp = UUID.fromString(JSON.readTree(body).path("id").asString());
		assertThat(draft(first).followUpFrom()).as("one at a time").isNull();
		mockMvc.perform(post(path + "/follow-up").with(user(email)).with(csrf())).andExpect(status().isConflict());
		mockMvc.perform(post("/api/v1/outreach/drafts/" + followUp + "/rewrite").with(user(email)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"useAi\":false,\"consent\":false}"))
				.andExpect(status().isConflict());
		mockMvc.perform(get("/api/v1/outreach/drafted-jobs").with(user(email))).andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].draftId").value(first.toString()));
		worker.drain();
		assertThat(GOOGLE.sent).as("written, not sent").hasSize(1);

		sends.send(email, new SendRequest(List.of(followUp)));
		assertThatThrownBy(() -> drafts.delete(email, first)).as("its follow-up is in the queue").isInstanceOf(ApiException.class);
		worker.drain();

		assertThat(GOOGLE.threads).containsExactly("", "thread-1");
		MimeMessage original = mime(GOOGLE.sent.get(0));
		MimeMessage reply = mime(GOOGLE.sent.get(1));
		assertThat(reply.getSubject()).isEqualTo("Re: " + original.getSubject());
		assertThat(reply.getHeader("In-Reply-To", null)).isEqualTo(original.getHeader("Message-ID", null));
		assertThat(reply.getHeader("References", null)).isEqualTo(original.getHeader("Message-ID", null));
		assertThat(reply.getHeader("List-Unsubscribe-Post", null)).isEqualTo("List-Unsubscribe=One-Click");
		assertThat(draft(first).followUpsSent()).isEqualTo(1);
		assertThat(draft(first).followUpFrom()).isAfter(Instant.now().plus(Duration.ofDays(4)));
		assertThatThrownBy(() -> drafts.delete(email, followUp)).as("removing it would reset the count and the wait")
				.isInstanceOf(ApiException.class);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM applications", Integer.class)).isEqualTo(1);
		assertThat(JSON.writeValueAsString(accounts.export(email))).contains("follow_up_to", "replied_at");

		// The last one says so; then there are none left. A Gmail thread that is gone doesn't stop it.
		aWeekPasses();
		UUID last = followUps.write(email, first).id();
		assertThat(draft(last).content()).contains("I won't write about it again.");
		GOOGLE.sendReplies.add(new Reply(404, "{\"error\":{\"status\":\"NOT_FOUND\"}}"));
		sends.send(email, new SendRequest(List.of(last)));
		worker.drain();
		assertThat(GOOGLE.threads).containsExactly("", "thread-1", "thread-1", "");
		assertThat(mime(GOOGLE.sent.getLast()).getHeader("References", null))
				.contains(original.getHeader("Message-ID", null), reply.getHeader("Message-ID", null));
		assertThat(draft(last).status()).isEqualTo("SENT");
		aWeekPasses();
		assertThat(draft(first).followUpFrom()).isNull();
		assertThatThrownBy(() -> followUps.write(email, first)).isInstanceOf(ApiException.class);
	}

	@Test
	void anAnswerABounceOrAnOptOutEndsTheFollowUps() throws Exception {
		UUID answered = sentDraft(owner, "talent@northwind.example");
		UUID bounced = sentDraft(owner, "careers@brightpath.example");
		UUID optedOut = sentDraft(owner, "jobs@quiet.example");
		aWeekPasses();
		UUID open = followUps.write(email, answered).id();
		mockMvc.perform(put("/api/v1/outreach/drafts/" + answered + "/reply").with(user(email)).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"replied\":true}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.repliedAt").isNotEmpty())
				.andExpect(jsonPath("$.followUpFrom").isEmpty());
		assertThat(draft(open).status()).isEqualTo("CLOSED");
		assertThatThrownBy(() -> followUps.write(email, answered)).isInstanceOf(ApiException.class);
		followUps.replied(email, answered, false);
		assertThat(draft(answered).followUpFrom()).as("taken back").isNotNull();

		sends.bounced(email, bounced);
		assertThat(draft(bounced).followUpFrom()).isNull();

		UUID closing = followUps.write(email, optedOut).id();
		suppression.suppress("jobs@quiet.example", SuppressionService.Reason.OPTED_OUT);
		assertThat(draft(closing).status()).isEqualTo("CLOSED");
		assertThat(draft(closing).notice()).contains("closed this follow-up");
		assertThatThrownBy(() -> followUps.write(email, optedOut)).isInstanceOf(ApiException.class);

		// Nobody else can follow up, or answer for, this candidate's emails.
		String stranger = "stranger-" + UUID.randomUUID() + "@example.com";
		account(stranger);
		for (String action : List.of("/follow-up", "/reply", "/cv")) {
			var request = action.equals("/follow-up") ? post("/api/v1/outreach/drafts/" + answered + action)
					: put("/api/v1/outreach/drafts/" + answered + action);
			mockMvc.perform(request.with(user(stranger)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
					.content("{\"replied\":true,\"attach\":true}")).andExpect(status().isNotFound());
		}
		drafts.delete(email, answered);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM outreach_drafts WHERE id = ?", Integer.class, open)).isZero();
	}

	@Test
	void anExpiredAccessTokenIsRefreshedAndA401IsRetriedOnceWithANewOne() throws Exception {
		connect();
		UUID id = readyDraft("Backend Engineer", "talent@northwind.example");
		GOOGLE.sendReplies.add(new Reply(401, "{\"error\":{\"status\":\"UNAUTHENTICATED\"}}"));

		sends.send(email, new SendRequest(List.of(id)));
		worker.drain();

		assertThat(GOOGLE.authorizations).containsExactly("Bearer ya29.access-1", "Bearer ya29.access-2");
		assertThat(draft(id).status()).isEqualTo("SENT");
		assertThat(GOOGLE.refreshes.get()).isEqualTo(1);

		// An access token about to expire is refreshed before use.
		UUID next = readyDraft("Data Engineer", "careers@brightpath.example");
		jdbc.update("UPDATE gmail_connections SET access_expires_at = now() + interval '10 seconds'");
		sends.send(email, new SendRequest(List.of(next)));
		worker.drain();
		assertThat(GOOGLE.authorizations.getLast()).isEqualTo("Bearer ya29.access-3");
		assertThat(draft(next).status()).isEqualTo("SENT");
	}

	@Test
	void anyGmailProblemPausesTheQueueUntilTheCandidateResumesIt() throws Exception {
		connect();
		UUID id = readyDraft("Backend Engineer", "talent@northwind.example");
		GOOGLE.sendReplies.add(new Reply(429, "{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\"}}"));

		sends.send(email, new SendRequest(List.of(id)));
		worker.drain();

		assertThat(draft(id).status()).as("Gmail sent nothing, so it waits in the queue").isEqualTo("SENDING");
		assertThat(jdbc.queryForObject("SELECT status FROM email_sends WHERE draft_id = ?", String.class, id)).isEqualTo("QUEUED");
		mockMvc.perform(get("/api/v1/outreach/sends").with(user(email)))
				.andExpect(jsonPath("$.paused").value(true)).andExpect(jsonPath("$.pauseCode").value("GMAIL_RATE_LIMITED"))
				.andExpect(jsonPath("$.pauseText").value(org.hamcrest.Matchers.containsString("slow down")))
				.andExpect(jsonPath("$.sentToday").value(0));
		worker.drain();
		assertThat(GOOGLE.sent).as("a paused queue sends nothing").hasSize(1);

		mockMvc.perform(post("/api/v1/outreach/sends/resume").with(user(email)).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.paused").value(false));
		worker.drain();
		assertThat(draft(id).status()).isEqualTo("SENT");
		assertThat(GOOGLE.sent).hasSize(2);
	}

	@Test
	void anEmailThatMayHaveGoneOutIsNeverSentAgainOnItsOwn() throws Exception {
		connect();
		UUID id = readyDraft("Backend Engineer", "talent@northwind.example");
		GOOGLE.sendReplies.add(new Reply(503, "{}"));

		sends.send(email, new SendRequest(List.of(id)));
		worker.drain();
		worker.drain();

		assertThat(GOOGLE.sent).hasSize(1);
		OutreachResponses.Draft back = draft(id);
		assertThat(back.status()).isEqualTo("READY");
		assertThat(back.errorCode()).isEqualTo("SEND_UNCONFIRMED");
		assertThat(back.notice()).contains("Sent folder");
		assertThat(jdbc.queryForObject("SELECT status FROM email_sends WHERE draft_id = ?", String.class, id)).isEqualTo("UNKNOWN");
		assertThat(sends.state(email).pauseCode()).isEqualTo("SEND_UNCONFIRMED");

		// A run that stopped between claiming a send and hearing back leaves a claim: it is handed back, not sent.
		UUID other = readyDraft("Data Engineer", "careers@brightpath.example");
		sends.send(email, new SendRequest(List.of(other)));
		jdbc.update("UPDATE email_sends SET status = 'SENDING', attempted_at = now() WHERE draft_id = ?", other);
		worker.drain();
		assertThat(GOOGLE.sent).hasSize(1);
		assertThat(draft(other).status()).isEqualTo("READY");
		assertThat(draft(other).errorCode()).isEqualTo("SEND_UNCONFIRMED");
	}

	@Test
	void googleRefusingTheGrantAsksTheCandidateToReconnect() throws Exception {
		connect();
		UUID id = readyDraft("Backend Engineer", "talent@northwind.example");
		jdbc.update("UPDATE gmail_connections SET access_expires_at = now() - interval '1 minute'");
		GOOGLE.refreshError = "invalid_grant";

		sends.send(email, new SendRequest(List.of(id)));
		worker.drain();

		assertThat(GOOGLE.sent).isEmpty();
		assertThat(draft(id).status()).isEqualTo("SENDING");
		assertThat(sends.state(email).pauseCode()).isEqualTo("GMAIL_RECONNECT");
		assertThat(sends.state(email).gmail()).isEqualTo("RECONNECT");
		assertThatThrownBy(() -> sends.send(email, new SendRequest(List.of(readyDraft("Data Engineer", "x@co.example")))))
				.isInstanceOf(ApiException.class).extracting(e -> ((ApiException) e).code()).isEqualTo("GMAIL_NOT_CONNECTED");
	}

	@Test
	void suppressedBouncedAndOverLimitAddressesAreHeldBack() throws Exception {
		connect();
		UUID optedOut = readyDraft("Backend Engineer", "talent@northwind.example");
		UUID fine = readyDraft("Data Engineer", "careers@brightpath.example");
		sends.send(email, new SendRequest(List.of(optedOut, fine)));

		// The address opts out while its email waits in the queue.
		suppression.suppress("talent@northwind.example", SuppressionService.Reason.OPTED_OUT);
		worker.drain();

		assertThat(GOOGLE.sent).hasSize(1);
		assertThat(mime(GOOGLE.sent.getFirst()).getAllRecipients()[0].toString()).isEqualTo("careers@brightpath.example");
		assertThat(draft(optedOut).status()).isEqualTo("NEEDS_USER");
		assertThat(draft(optedOut).recipient()).isNull();

		// Three emails from anyone to one address in a week; a fourth is held back.
		UUID busy = readyDraft("Platform Engineer", "hiring@busy.example");
		UUID someone = account("someone-" + UUID.randomUUID() + "@example.com");
		for (int i = 0; i < 3; i++) {
			jdbc.update("INSERT INTO email_sends (id, user_id, recipient_hash, status, attempted_at, gmail_message_id) "
					+ "VALUES (?, ?, ?, 'SENT', now(), 'x')", UUID.randomUUID(), someone, EmailHash.of("hiring@busy.example"));
		}
		var result = sends.send(email, new SendRequest(List.of(busy)));
		assertThat(result.queued()).isEmpty();
		assertThat(result.skipped()).extracting(OutreachResponses.SendSkipped::reason).containsExactly("RECIPIENT_LIMIT");

		// A bounce the candidate reports stops their sends to that address; a second candidate's report stops everyone's.
		mockMvc.perform(post("/api/v1/outreach/drafts/" + fine + "/bounced").with(user(email)).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.bouncedAt").isNotEmpty());
		assertThat(suppression.suppressed("careers@brightpath.example")).isFalse();
		UUID again = readyDraft("QA Engineer", "careers@brightpath.example");
		assertThat(sends.send(email, new SendRequest(List.of(again))).skipped())
				.extracting(OutreachResponses.SendSkipped::reason).containsExactly("BOUNCED");
		String otherEmail = "other-" + UUID.randomUUID() + "@example.com";
		UUID other = account(otherEmail);
		UUID theirs = sentDraft(other, "careers@brightpath.example");
		sends.bounced(otherEmail, theirs);
		assertThat(suppression.suppressed("careers@brightpath.example")).isTrue();
		assertThatThrownBy(() -> sends.bounced(email, untouchedReady())).isInstanceOf(ApiException.class);
	}

	@Test
	void theDailyLimitHoldsTheRestUntilTheOldestSendIsADayOld() throws Exception {
		connect();
		List<UUID> ids = List.of(readyDraft("A Engineer", "a@one.example"), readyDraft("B Engineer", "b@two.example"),
				readyDraft("C Engineer", "c@three.example"), readyDraft("D Engineer", "d@four.example"));

		sends.send(email, new SendRequest(ids));
		worker.drain();

		assertThat(GOOGLE.sent).hasSize(3);
		OutreachResponses.SendQueue queue = sends.state(email);
		assertThat(queue.queued()).isEqualTo(1);
		assertThat(queue.sentToday()).isEqualTo(3);
		assertThat(queue.paused()).isFalse();
		assertThat(queue.nextAt()).isAfter(Instant.now().plusSeconds(23 * 3600));
		assertThat(draft(ids.get(3)).status()).isEqualTo("SENDING");
	}

	@Test
	void aWaitingEmailCanBeCancelledButNotDeletedOrMarkedSent() throws Exception {
		connect();
		UUID id = readyDraft("Backend Engineer", "talent@northwind.example");
		sends.send(email, new SendRequest(List.of(id)));

		assertThatThrownBy(() -> drafts.delete(email, id)).isInstanceOf(ApiException.class);
		mockMvc.perform(post("/api/v1/outreach/drafts/" + id + "/sent").with(user(email)).with(csrf()))
				.andExpect(status().isConflict());
		mockMvc.perform(post("/api/v1/outreach/drafts/" + id + "/cancel-send").with(user(email)).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY"));
		worker.drain();

		assertThat(GOOGLE.sent).isEmpty();
		assertThat(jdbc.queryForObject("SELECT status FROM email_sends WHERE draft_id = ?", String.class, id)).isEqualTo("CANCELLED");
		mockMvc.perform(post("/api/v1/outreach/drafts/" + id + "/cancel-send").with(user(email)).with(csrf()))
				.andExpect(status().isConflict());
		// Another candidate can't see or touch it.
		String stranger = "stranger-" + UUID.randomUUID() + "@example.com";
		account(stranger);
		mockMvc.perform(post("/api/v1/outreach/drafts/" + id + "/cancel-send").with(user(stranger)).with(csrf()))
				.andExpect(status().isNotFound());
		mockMvc.perform(post("/api/v1/outreach/sends").with(user(stranger)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"draftIds\":[\"" + id + "\"]}")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("GMAIL_NOT_CONNECTED"));
	}

	@Test
	void disconnectingAndDeletingTheAccountRevokeTheGrantAtGoogle() throws Exception {
		connect();
		mockMvc.perform(delete("/api/v1/gmail").with(user(email)).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.connected").value(false));
		assertThat(GOOGLE.revoked).containsExactly("1//refresh-1");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM gmail_connections", Integer.class)).isZero();

		connect();
		UUID id = readyDraft("Backend Engineer", "talent@northwind.example");
		sends.send(email, new SendRequest(List.of(id)));
		accounts.delete(email, email);

		assertThat(GOOGLE.revoked).containsExactly("1//refresh-1", "1//refresh-2");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM email_sends", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM gmail_connections", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM background_tasks WHERE kind = 'GMAIL_SEND'", Integer.class)).isZero();
	}

	// --- helpers ---

	private Map<String, String> startConnect(MockHttpSession session) throws Exception {
		String body = mockMvc.perform(post("/api/v1/gmail/connect").session(session).with(user(email)).with(csrf()))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		URI url = URI.create(JSON.readTree(body).path("url").asString());
		assertThat(url.getHost()).isEqualTo("accounts.google.example");
		Map<String, String> query = new HashMap<>();
		for (String pair : url.getRawQuery().split("&")) {
			String[] kv = pair.split("=", 2);
			query.put(kv[0], URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
		}
		GOOGLE.challenge = query.get("code_challenge");
		return query;
	}

	/** Connects Gmail through the real flow; returns where the browser was sent. */
	private String connect() throws Exception {
		MockHttpSession session = new MockHttpSession();
		Map<String, String> query = startConnect(session);
		return mockMvc.perform(get("/api/v1/gmail/callback").param("code", "good-code").param("state", query.get("state"))
				.session(session).with(user(email))).andReturn().getResponse().getHeader("Location");
	}

	private OutreachResponses.Draft draft(UUID id) {
		return drafts.list(email).stream().filter(d -> d.id().equals(id)).findFirst().orElseThrow();
	}

	/** Stores a CV for the candidate in place of the one on file. */
	private void cv(String filename, byte[] content) throws IOException {
		String key = "resume/" + UUID.randomUUID() + ".pdf";
		storage.current().put(key, content, "application/pdf");
		jdbc.update("DELETE FROM resumes WHERE user_id = ?", owner);
		jdbc.update("""
				INSERT INTO resumes (user_id, original_filename, object_key, file_extension, mime_type, file_size, upload_status,
				    storage_provider, malware_scan_status)
				VALUES (?, ?, ?, 'pdf', 'application/pdf', ?, 'AVAILABLE', 'local', 'NOT_CONFIGURED')
				""", owner, filename, key, content.length);
	}

	private void track(UUID draft, String stage) {
		jdbc.update("INSERT INTO applications (id, user_id, job_id, stage) SELECT ?, user_id, job_id, ? FROM outreach_drafts "
				+ "WHERE id = ?", UUID.randomUUID(), stage, draft);
	}

	/** The stage of the application for a draft's listing, or null when it isn't tracked. */
	private String stage(UUID draft) {
		return jdbc.queryForList("SELECT a.stage FROM applications a JOIN outreach_drafts d ON d.job_id = a.job_id "
				+ "AND d.user_id = a.user_id WHERE d.id = ?", String.class, draft).stream().findFirst().orElse(null);
	}

	private void aWeekPasses() {
		jdbc.update("UPDATE outreach_drafts SET sent_at = sent_at - interval '7 days'");
		jdbc.update("UPDATE email_sends SET attempted_at = attempted_at - interval '7 days', "
				+ "finished_at = finished_at - interval '7 days'");
	}

	private UUID untouchedReady() {
		return readyDraft("Support Engineer", "support@else.example");
	}

	private UUID readyDraft(String title, String to) {
		UUID job = job(title);
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO outreach_drafts (id, user_id, job_id, draft_type, content, ai_model, prompt_version, generator, style,
				    status, subject, recipient_email, recipient_hash, recipient_name, recipient_source, recipient_source_url, ready_at)
				VALUES (?, ?, ?, 'EMAIL', ?, 'none', 'it', 'TEMPLATE', 'GAP_PROOF', 'READY', ?, ?, ?, NULL, 'COMPANY_SITE',
				    'https://northwind.example/careers', now())
				""", id, owner, job, "Hello Northwind Labs team,\n\nI'd like to apply for the " + title + " role.\n\nBest regards,\nAsha Rao",
				"About the " + title + " role", to, EmailHash.of(to));
		return id;
	}

	private UUID sentDraft(UUID user, String to) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO outreach_drafts (id, user_id, job_id, draft_type, content, ai_model, prompt_version, generator, style,
				    status, subject, recipient_email, recipient_hash, recipient_source, ready_at, sent_at, sent_via)
				VALUES (?, ?, ?, 'EMAIL', 'Hello', 'none', 'it', 'TEMPLATE', 'GAP_PROOF', 'SENT', 'Hi', ?, ?, 'CANDIDATE', now(), now(),
				    'MANUAL')
				""", id, user, job("Other role"), to, EmailHash.of(to));
		return id;
	}

	private UUID job(String title) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO jobs (id, company_id, source_id, external_id, title, description, apply_url, source_url,
				    normalized_title, normalized_company, normalized_location, normalized_description)
				VALUES (?, ?, ?, ?, ?, 'Build things.', ?, ?, ?, 'it', '', 'build things.')
				""", id, company, source, id.toString(), title, "https://listings.example/" + id, "https://listings.example/" + id,
				title.toLowerCase(Locale.ROOT));
		return id;
	}

	private UUID account(String address) {
		UUID id = jdbc.queryForObject("INSERT INTO users (email, email_verified_at) VALUES (?, now()) RETURNING id", UUID.class,
				address);
		jdbc.update("INSERT INTO candidate_profiles (user_id, full_name) VALUES (?, 'Asha Rao')", id);
		return id;
	}

	private static MimeMessage mime(byte[] raw) throws Exception {
		return new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(raw));
	}

	private static String key() {
		byte[] key = new byte[32];
		new SecureRandom().nextBytes(key);
		return Base64.getEncoder().encodeToString(key);
	}

	private record Reply(int status, String body) { }

	/** Google's token, revocation and Gmail send endpoints, as far as Lumio uses them. */
	private static final class Google {

		final HttpServer server;
		volatile String scope;
		volatile boolean emailVerified;
		volatile String refreshError;
		volatile String challenge;
		volatile boolean verifierMatched;
		final AtomicInteger exchanges = new AtomicInteger();
		final AtomicInteger refreshes = new AtomicInteger();
		final AtomicInteger accessTokens = new AtomicInteger();
		final AtomicInteger refreshTokens = new AtomicInteger();
		final AtomicInteger messages = new AtomicInteger();
		final List<String> revoked = new CopyOnWriteArrayList<>();
		final List<byte[]> sent = new CopyOnWriteArrayList<>();
		final List<String> authorizations = new CopyOnWriteArrayList<>();
		/** The thread each message was sent to; empty for a new one. */
		final List<String> threads = new CopyOnWriteArrayList<>();
		final Deque<Reply> sendReplies = new ArrayDeque<>();

		Google() {
			try {
				server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			}
			catch (IOException exception) {
				throw new UncheckedIOException(exception);
			}
			server.createContext("/token", this::token);
			server.createContext("/revoke", exchange -> {
				revoked.add(form(exchange).get("token"));
				reply(exchange, 200, "");
			});
			server.createContext("/send", this::send);
			server.start();
			reset();
		}

		void reset() {
			scope = "openid email " + GmailGrant.SEND_SCOPE + " https://www.googleapis.com/auth/userinfo.email";
			emailVerified = true;
			refreshError = null;
			challenge = null;
			verifierMatched = false;
			exchanges.set(0);
			refreshes.set(0);
			accessTokens.set(0);
			refreshTokens.set(0);
			messages.set(0);
			revoked.clear();
			sent.clear();
			authorizations.clear();
			threads.clear();
			synchronized (sendReplies) {
				sendReplies.clear();
			}
		}

		private void token(HttpExchange exchange) throws IOException {
			Map<String, String> form = form(exchange);
			if (!"it-client".equals(form.get("client_id")) || !"it-secret".equals(form.get("client_secret"))) {
				reply(exchange, 401, "{\"error\":\"invalid_client\"}");
				return;
			}
			var json = JSON.createObjectNode();
			if ("authorization_code".equals(form.get("grant_type"))) {
				exchanges.incrementAndGet();
				verifierMatched = challenge != null && challenge.equals(GmailGrant.challenge(form.getOrDefault("code_verifier", "")));
				if (!"good-code".equals(form.get("code")) || !verifierMatched) {
					reply(exchange, 400, "{\"error\":\"invalid_grant\"}");
					return;
				}
				json.put("refresh_token", "1//refresh-" + refreshTokens.incrementAndGet());
				json.put("id_token", idToken());
				json.put("scope", scope);
			}
			else {
				refreshes.incrementAndGet();
				if (refreshError != null) {
					reply(exchange, 400, "{\"error\":\"" + refreshError + "\"}");
					return;
				}
			}
			json.put("access_token", "ya29.access-" + accessTokens.incrementAndGet());
			json.put("expires_in", 3599);
			json.put("token_type", "Bearer");
			reply(exchange, 200, JSON.writeValueAsString(json));
		}

		private void send(HttpExchange exchange) throws IOException {
			authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
			JsonNode body = JSON.readTree(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			String thread = body.path("threadId").asString("");
			threads.add(thread);
			sent.add(Base64.getUrlDecoder().decode(body.path("raw").asString()));
			Reply next;
			synchronized (sendReplies) {
				next = sendReplies.poll();
			}
			if (next != null) {
				reply(exchange, next.status(), next.body());
				return;
			}
			int n = messages.incrementAndGet();
			reply(exchange, 200, "{\"id\":\"msg-" + n + "\",\"threadId\":\"" + (thread.isEmpty() ? "thread-" + n : thread) + "\",\"labelIds\":[\"SENT\"]}");
		}

		private String idToken() {
			var claims = JSON.createObjectNode();
			claims.put("iss", "https://accounts.google.com");
			claims.put("aud", "it-client");
			claims.put("exp", Instant.now().getEpochSecond() + 3600);
			claims.put("email", "Asha.Rao@mail.example");
			claims.put("email_verified", emailVerified);
			Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
			return encoder.encodeToString("{\"alg\":\"RS256\"}".getBytes(StandardCharsets.UTF_8)) + "."
					+ encoder.encodeToString(JSON.writeValueAsString(claims).getBytes(StandardCharsets.UTF_8)) + ".sig";
		}

		private static Map<String, String> form(HttpExchange exchange) throws IOException {
			Map<String, String> values = new HashMap<>();
			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			for (String pair : body.split("&")) {
				if (pair.isEmpty()) continue;
				String[] kv = pair.split("=", 2);
				values.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
						kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
			}
			return values;
		}

		private static void reply(HttpExchange exchange, int status, String body) throws IOException {
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
			try (var out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		}
	}
}
