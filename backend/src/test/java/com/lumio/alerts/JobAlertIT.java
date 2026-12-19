package com.lumio.alerts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.alerts.api.JobAlertService;
import com.lumio.auth.api.AccountDataService;
import com.lumio.common.tasks.TaskQueue;
import com.lumio.common.tasks.TaskWorker;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.jobs.api.MatchListService;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

/** New matches by email: who gets them, what is in them, that none repeats, and how they stop. */
@SpringBootTest(properties = {"lumio.alerts.enabled=true", "lumio.alerts.from=\"Pentalamp <jobs@pentalamp.example>\"",
		"lumio.auth.base-url=https://app.example", "lumio.public-api-url=https://api.example/", "lumio.tasks.workers=0",
		"lumio.tasks.initial-delay-ms=3600000", "lumio.alerts.initial-delay-ms=3600000", "lumio.contacts.prefetch.top=0"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class JobAlertIT {

	private static final String PATH = "/api/v1/job-alerts";
	private static final String ASHA = "asha@example.com";
	private static final String IMPORTER = "importer@example.com";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@MockitoBean private JavaMailSender mail;

	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private JobAlertService alerts;
	@Autowired private CandidateJobsService jobs;
	@Autowired private MatchListService matches;
	@Autowired private AccountDataService data;
	@Autowired private TaskQueue tasks;
	@Autowired private TaskWorker worker;

	@BeforeEach
	void reset() {
		jdbc.execute("TRUNCATE job_source_references, jobs, job_sources, users, companies, background_tasks CASCADE");
		jdbc.update("INSERT INTO users (email, email_verified_at) VALUES (?, now()), (?, now())", ASHA, IMPORTER);
		jdbc.update("INSERT INTO candidate_profiles(user_id, graduation_year, location, target_roles, verified_resume_facts) "
				+ "VALUES (?, 2026, 'Pune', '{Software Engineer}', ?::jsonb)", id(ASHA), "{\"data\":{\"identity\":{},"
				+ "\"skills\":[\"Java\",\"SQL\"],\"education\":[],\"experience\":[],\"projects\":[]}}");
		when(mail.createMimeMessage()).thenAnswer(call -> new MimeMessage((Session) null));
	}

	@Test
	void alertsAreOffUntilChosenAndNeedAProvenAddress() throws Exception {
		mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
		mockMvc.perform(put(PATH).with(user(ASHA)).contentType(MediaType.APPLICATION_JSON).content("{\"frequency\":\"DAILY\"}"))
				.andExpect(status().isForbidden());
		mockMvc.perform(get(PATH).with(user(ASHA))).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true))
				.andExpect(jsonPath("$.frequency").value("OFF")).andExpect(jsonPath("$.addressProven").value(true))
				.andExpect(jsonPath("$.hasSkills").value(true)).andExpect(jsonPath("$.nextAt").value(nullValue()));

		choose(ASHA, "DAILY").andExpect(status().isOk()).andExpect(jsonPath("$.frequency").value("DAILY"));
		Instant next = nextAt();
		assertThat(next).isAfter(Instant.now()).isBefore(Instant.now().plus(1, ChronoUnit.DAYS).plusSeconds(60));
		assertThat(next.toString()).endsWith("T02:30:00Z");
		choose(ASHA, "DAILY");
		assertThat(nextAt()).isEqualTo(next);
		choose(ASHA, "OFF").andExpect(jsonPath("$.frequency").value("OFF")).andExpect(jsonPath("$.nextAt").value(nullValue()));
		choose(ASHA, "HOURLY").andExpect(status().isBadRequest());
		mockMvc.perform(put(PATH).with(user(ASHA)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest());

		jdbc.update("UPDATE users SET email_verified_at = NULL WHERE email = ?", ASHA);
		choose(ASHA, "DAILY").andExpect(status().isConflict());
		mockMvc.perform(get(PATH).with(user(ASHA))).andExpect(jsonPath("$.addressProven").value(false));
	}

	@Test
	void sendsOnlyNewMatchesAndNeverTheSameOneTwice() throws Exception {
		UUID developer = listing("Java Developer", "Java and SQL required. Freshers welcome.");
		listing("Digital Marketing Executive", "SEO required.");
		listing("Senior Java Developer", "Java and SQL required. 8 years of experience.");
		UUID old = listing("Java Developer - Old", "Java and SQL required.");
		jdbc.update("UPDATE jobs SET first_seen_at = now() - interval '9 days' WHERE id = ?", old);
		UUID stale = listing("Java Developer - Stale", "Java and SQL required.");
		jdbc.update("UPDATE jobs SET published_at = now() - interval '60 days' WHERE id = ?", stale);
		jobs.save(ASHA, listing("Java Developer - Saved", "Java and SQL required."));
		UUID tracked = listing("Java Developer - Tracked", "Java and SQL required.");
		jdbc.update("INSERT INTO applications(id, user_id, job_id, stage) VALUES (?, ?, ?, 'APPLIED')", UUID.randomUUID(), id(ASHA), tracked);
		matches.hide(ASHA, listing("Java Developer - Hidden", "Java and SQL required."));
		jobs.importJob(ASHA, request("Java Developer - Mine", "Java and SQL required."));
		choose(ASHA, "DAILY");

		assertThat(alerts.queueDue()).isZero();
		makeDue();
		assertThat(alerts.queueDue()).isEqualTo(1);
		assertThat(alerts.queueDue()).isZero();
		assertThat(tasks.outstanding(JobAlertService.TASK)).isEqualTo(1);
		worker.drain();

		MimeMessage first = sent(1);
		assertThat(first.getAllRecipients()).extracting(Object::toString).containsExactly(ASHA);
		assertThat(first.getFrom()[0]).hasToString("Pentalamp <jobs@pentalamp.example>");
		assertThat(first.getSubject()).isEqualTo("New match: Java Developer at Acme");
		assertThat(first.getHeader("List-Unsubscribe-Post", null)).isEqualTo("List-Unsubscribe=One-Click");
		String raw = raw(first);
		assertThat(raw).contains("text/plain", "text/html", "https://app.example/jobs/" + developer)
				.doesNotContain("Marketing", "Senior", "Old", "Stale", "Saved", "Tracked", "Hidden", "Mine");
		assertThat(nextAt()).isAfter(Instant.now());

		makeDue();
		alerts.send(id(ASHA));
		verify(mail).send(any(MimeMessage.class));

		UUID later = listing("Backend Developer", "Java and SQL required.");
		makeDue();
		alerts.send(id(ASHA));
		assertThat(raw(sent(2))).contains("/jobs/" + later).doesNotContain(developer.toString());

		assertThat(data.export(ASHA).get("jobAlerts").get(0).path("frequency").asString()).isEqualTo("DAILY");
		assertThat(data.export(ASHA).get("jobAlerts").toString()).doesNotContain("ja1.");
		assertThat(data.export(ASHA).get("jobAlertsSent").size()).isEqualTo(2);
	}

	@Test
	void theBestTenAreShownAndTheRestCounted() throws Exception {
		for (String team : new String[] {"Maps", "Chat", "Video", "Search", "Orders", "Billing", "Payments", "Travel", "Music", "Health",
				"Sports", "Books"}) {
			listing("Java Developer - " + team, "Java and SQL required for " + team + ".");
		}
		choose(ASHA, "WEEKLY");
		makeDue();
		alerts.send(id(ASHA));

		MimeMessage message = sent(1);
		assertThat(message.getSubject()).isEqualTo("12 new jobs match your profile");
		assertThat(raw(message)).contains("2 more new matches are on Pentalamp");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM job_alert_items", Integer.class)).isEqualTo(10);
	}

	@Test
	void theLinkInTheEmailStopsAlertsWithoutSigningIn() throws Exception {
		listing("Java Developer", "Java and SQL required.");
		choose(ASHA, "DAILY");
		makeDue();
		alerts.send(id(ASHA));
		String link = sent(1).getHeader("List-Unsubscribe", null);
		assertThat(link).startsWith("<https://api.example/api/v1/job-alerts/one-click?t=ja1.").endsWith(">");
		String token = link.substring(link.indexOf("t=") + 2, link.length() - 1);

		mockMvc.perform(get(PATH + "/one-click").param("t", token)).andExpect(status().isSeeOther())
				.andExpect(header().string("Location", "https://app.example/job-alerts/stop?t=" + token));
		mockMvc.perform(get(PATH + "/one-click").param("t", "//evil.example")).andExpect(status().isSeeOther())
				.andExpect(header().string("Location", "https://app.example/job-alerts/stop"));
		assertThat(frequency()).isEqualTo("DAILY");

		mockMvc.perform(post(PATH + "/one-click").param("t", "ja1." + "a".repeat(43))).andExpect(status().isBadRequest());
		mockMvc.perform(post(PATH + "/one-click")).andExpect(status().isBadRequest());
		mockMvc.perform(post(PATH + "/one-click").param("t", token)).andExpect(status().isOk());
		mockMvc.perform(post(PATH + "/one-click").param("t", token)).andExpect(status().isOk());
		assertThat(frequency()).isEqualTo("OFF");
		listing("Backend Developer", "Java and SQL required.");
		alerts.send(id(ASHA));
		assertThat(alerts.queueDue()).isZero();
		verify(mail).send(any(MimeMessage.class));

		// Links in old emails still work after alerts are turned on again.
		choose(ASHA, "WEEKLY");
		mockMvc.perform(post(PATH + "/one-click").param("t", token)).andExpect(status().isOk());
		assertThat(frequency()).isEqualTo("OFF");
	}

	@Test
	void aRefusedEmailIsTriedAgainAndThenWaitsForTheNextMorning() throws Exception {
		UUID job = listing("Java Developer", "Java and SQL required.");
		choose(ASHA, "DAILY");
		doThrow(new MailSendException("refused")).when(mail).send(any(MimeMessage.class));
		for (int attempt = 1; attempt <= 4; attempt++) {
			makeDue();
			alerts.send(id(ASHA));
			assertThat(jdbc.queryForObject("SELECT count(*) FROM job_alert_items", Integer.class)).isZero();
			assertThat(nextAt()).isCloseTo(Instant.now().plus(1, ChronoUnit.HOURS), within(1, ChronoUnit.MINUTES));
		}
		makeDue();
		alerts.send(id(ASHA));
		assertThat(nextAt().toString()).endsWith("T02:30:00Z");
		assertThat(jdbc.queryForObject("SELECT sent_at IS NULL AND searched_at IS NULL AND failures = 0 FROM job_alerts", Boolean.class)).isTrue();

		clearInvocations(mail);
		doNothing().when(mail).send(any(MimeMessage.class));
		makeDue();
		alerts.send(id(ASHA));
		assertThat(raw(sent(1))).contains("/jobs/" + job);
	}

	@Test
	void stoppingWhileAnEmailIsBeingSentStands() throws Exception {
		listing("Java Developer", "Java and SQL required.");
		choose(ASHA, "DAILY");
		doAnswer(call -> {
			jdbc.update("UPDATE job_alerts SET frequency = 'OFF', next_at = NULL");
			throw new MailSendException("refused");
		}).when(mail).send(any(MimeMessage.class));
		makeDue();
		alerts.send(id(ASHA));
		assertThat(frequency()).isEqualTo("OFF");
	}

	@Test
	void nothingGoesToAnAddressThatIsNoLongerProvenOrWithNothingNew() throws Exception {
		choose(ASHA, "DAILY");
		makeDue();
		alerts.send(id(ASHA));
		assertThat(nextAt()).isAfter(Instant.now());

		listing("Java Developer", "Java and SQL required.");
		jdbc.update("UPDATE users SET email_verified_at = NULL WHERE email = ?", ASHA);
		makeDue();
		alerts.send(id(ASHA));
		verify(mail, never()).send(any(MimeMessage.class));
		assertThat(nextAt()).isAfter(Instant.now());
	}

	private ResultActions choose(String email, String frequency) throws Exception {
		return mockMvc.perform(put(PATH).with(user(email)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"frequency\":\"" + frequency + "\"}"));
	}

	private MimeMessage sent(int times) throws Exception {
		ArgumentCaptor<MimeMessage> messages = ArgumentCaptor.forClass(MimeMessage.class);
		verify(mail, atLeast(1)).send(messages.capture());
		assertThat(messages.getAllValues()).hasSize(times);
		MimeMessage last = messages.getAllValues().get(times - 1);
		last.saveChanges();
		return last;
	}

	private static String raw(MimeMessage message) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		message.writeTo(out);
		// Long lines are folded with "=" at the end when a part is quoted-printable.
		return out.toString(StandardCharsets.UTF_8).replace("=\r\n", "").replace("=3D", "=");
	}

	private void makeDue() {
		jdbc.update("UPDATE job_alerts SET next_at = now() - interval '1 minute' WHERE frequency <> 'OFF'");
	}

	private Instant nextAt() {
		return jdbc.queryForObject("SELECT next_at FROM job_alerts", Timestamp.class).toInstant();
	}

	private String frequency() {
		return jdbc.queryForObject("SELECT frequency FROM job_alerts", String.class);
	}

	private UUID id(String email) {
		return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, email);
	}

	private UUID listing(String title, String description) {
		UUID id = jobs.importJob(IMPORTER, request(title, description)).id();
		jdbc.update("UPDATE jobs SET owner_user_id = NULL WHERE id = ?", id);
		return id;
	}

	private static CandidateJobsService.JobImportRequest request(String title, String description) {
		return new CandidateJobsService.JobImportRequest("https://careers.example/jobs/" + UUID.randomUUID(), title, "Acme", "Pune",
				"FULL_TIME", "ONSITE", description);
	}
}
