package com.lumio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.applications.api.ApplicationRequests;
import com.lumio.applications.api.ApplicationService;
import com.lumio.applications.domain.ApplicationStage;
import com.lumio.applications.reminders.ApplicationReminderController;
import com.lumio.applications.reminders.ApplicationReminderService;
import com.lumio.auth.api.AccountDataService;
import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.company.api.PublicHiringContactService;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.outreach.api.OutreachDraftService;
import com.lumio.outreach.api.OutreachRequests.GenerateRequest;

/** Cross-account access, data export and deletion, and contact removal. */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class OwnershipAndPrivacyIT {

	private static final String PASSWORD = "StudentPass123";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private MockMvc mockMvc;
	@Autowired private CandidateJobsService jobs;
	@Autowired private ApplicationService applications;
	@Autowired private ApplicationReminderService reminders;
	@Autowired private OutreachDraftService outreach;
	@Autowired private AccountDataService accounts;
	@Autowired private PublicHiringContactService contacts;
	@Autowired private UserAccountRepository users;
	@Autowired private PasswordEncoder passwords;
	@Autowired private JdbcTemplate jdbc;

	private String owner;
	private String intruder;
	private UUID job;
	private UUID application;
	private UUID reminder;
	private UUID draft;

	@BeforeEach
	void ownerHasData() {
		jdbc.execute("TRUNCATE job_source_references, jobs, job_sources, users, companies CASCADE");
		owner = account();
		intruder = account();
		jdbc.update("INSERT INTO candidate_profiles(user_id, full_name, verified_resume_facts) SELECT id, 'Owner Name', "
				+ "'{\"data\":{\"skills\":[\"Java\"]}}'::jsonb FROM users WHERE email=?", owner);
		job = jobs.importJob(owner, new CandidateJobsService.JobImportRequest("https://careers.example/jobs/1",
				"Java Developer", "Acme", "Pune", "FULL_TIME", "ONSITE", "Java required.")).id();
		jobs.save(owner, job);
		application = applications.create(owner, new ApplicationRequests.CreateRequest(job, ApplicationStage.APPLIED, "private note")).id();
		reminder = reminders.create(owner, new ApplicationReminderController.CreateRequest(application,
				Instant.now().plusSeconds(3600), "Asia/Kolkata", "Follow up")).id();
		draft = outreach.generate(owner, new GenerateRequest(job, "EMAIL", false, false)).id();
	}

	@Test
	void anotherAccountCannotReachAnyOfTheOwnersRecordsByChangingIds() throws Exception {
		List<MockHttpServletRequestBuilder> attempts = List.of(
				get("/api/v1/jobs/" + job), get("/api/v1/jobs/" + job + "/analysis"), put("/api/v1/jobs/" + job + "/saved"),
				json(post("/api/v1/jobs/" + job + "/reports"), "{\"reason\":\"FRAUD\"}"),
				json(put("/api/v1/applications/" + application), "{\"stage\":\"OFFER\"}"),
				post("/api/v1/applications/" + application + "/undo"), delete("/api/v1/applications/" + application),
				json(post("/api/v1/applications"), "{\"jobId\":\"" + job + "\"}"),
				json(post("/api/v1/reminders/" + reminder + "/snooze"), "{\"snoozedUntil\":\"2030-01-01T00:00:00Z\"}"),
				post("/api/v1/reminders/" + reminder + "/complete"), delete("/api/v1/reminders/" + reminder),
				json(put("/api/v1/outreach/drafts/" + draft), "{\"content\":\"changed\"}"),
				json(post("/api/v1/outreach/drafts/" + draft + "/regenerate"), "{\"useAi\":false,\"consent\":false}"), delete("/api/v1/outreach/drafts/" + draft),
				get("/api/v1/resume/me/readiness?jobId=" + job));
		for (MockHttpServletRequestBuilder attempt : attempts) {
			var response = mockMvc.perform(attempt.with(user(intruder)).with(csrf())).andReturn().getResponse();

			assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(404);
		}
		assertThat(jobs.search(intruder, CandidateJobsService.SearchRequest.firstPage()).items()).isEmpty();
		assertThat(applications.list(intruder)).isEmpty();
		assertThat(reminders.list(intruder)).isEmpty();
		assertThat(outreach.list(intruder)).isEmpty();
		assertThat(accounts.export(intruder).get("applications")).isEmpty();
		assertThat(applications.list(owner)).hasSize(1);
	}

	@Test
	void privateRoutesNeedASessionACsrfTokenAndOperatorsNeedTheAllowlist() throws Exception {
		for (String path : List.of("/api/v1/jobs", "/api/v1/applications", "/api/v1/account/export",
				"/api/v1/profile/me", "/api/v1/resume/me", "/actuator/metrics")) {
			mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
		}
		mockMvc.perform(delete("/api/v1/applications/" + application).with(user(owner))).andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/admin/job-reports").with(user(owner))).andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/contacts/admin/reports").with(user(owner))).andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/admin/metrics/events").with(user(owner))).andExpect(status().isForbidden());
		mockMvc.perform(get("/actuator/metrics").with(user(owner))).andExpect(status().isNotFound());
	}

	@Test
	void exportHoldsTheCandidatesDataButNoSecrets() {
		var export = accounts.export(owner);

		assertThat(export.get("applications").toString()).contains("private note");
		assertThat(export.get("drafts")).hasSize(1);
		assertThat(export.get("importedJobs")).hasSize(1);
		assertThat(export.toString()).doesNotContain("password_hash", "$2a$", "object_key");
	}

	@Test
	void deletionNeedsThePasswordAndRemovesEverything() throws Exception {
		mockMvc.perform(json(post("/api/v1/account/delete"), "{\"confirmation\":\"wrong-password1\"}")
				.with(user(owner)).with(csrf())).andExpect(status().isBadRequest());
		assertThat(users.findByEmail(owner)).isPresent();

		mockMvc.perform(json(post("/api/v1/account/delete"), "{\"confirmation\":\"" + PASSWORD + "\"}")
				.with(user(owner)).with(csrf())).andExpect(status().isOk());

		assertThat(users.findByEmail(owner)).isEmpty();
		for (String table : List.of("applications", "application_events", "application_reminders", "outreach_drafts",
				"saved_jobs", "candidate_profiles", "jobs", "job_sources", "job_source_references")) {
			assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class)).as(table).isZero();
		}
		assertThat(users.findByEmail(intruder)).isPresent();
	}

	@Test
	void contactsAreShownOnlyWithEvidenceAndConfidenceAndCanBeRemoved() {
		UUID strong = contacts.create(contact("Hiring Team", "0.9"));
		contacts.create(contact("Weak Guess", "0.3"));
		assertThat(contacts.forCompany("Acme")).singleElement().satisfies(c -> assertThat(c.id()).isEqualTo(strong));

		UUID reporter = users.findByEmail(owner).orElseThrow().id();
		contacts.report(reporter, strong, "REMOVAL", "Please remove");
		contacts.resolve(contacts.openReports().get(0).id(), true);

		assertThat(contacts.forCompany("Acme")).isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM public_hiring_contacts WHERE id=?", Integer.class, strong)).isZero();
		assertThat(contacts.openReports()).isEmpty();
	}

	private static PublicHiringContactService.NewContact contact(String name, String confidence) {
		return new PublicHiringContactService.NewContact("Acme", name, "Recruiting", null, null,
				"https://acme.example/careers", "Listed on the careers page.", new BigDecimal(confidence), true);
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
		return request.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private String account() {
		String email = "person-" + UUID.randomUUID() + "@example.com";
		users.save(new UserAccountEntity(UUID.randomUUID(), email, passwords.encode(PASSWORD), Instant.now()));
		return email;
	}
}
