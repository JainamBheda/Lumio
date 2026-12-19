package com.lumio.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.auth.api.AccountDataService;

/** Saved application answers: what is kept, what is refused, ownership, export and deletion. */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class ApplicationAnswersIT {

	private static final String OWNER = "answers.owner@example.com";
	private static final String OTHER = "answers.other@example.com";
	/** Deleting an account ends its sessions for good, so the deletion test has an account of its own. */
	private static final String LEAVING = "answers.leaving@example.com";
	private static final String PATH = "/api/v1/application-answers";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private AccountDataService accounts;

	@BeforeEach
	void reset() {
		jdbc.update("DELETE FROM users");
		jdbc.update("INSERT INTO users (email) VALUES (?), (?), (?)", OWNER, OTHER, LEAVING);
		jdbc.update("""
				INSERT INTO candidate_profiles (user_id, verified_resume_facts) SELECT id, ?::jsonb FROM users WHERE email = ?
				""", """
				{"data":{"identity":{"phone":"+91 90000 00001","linkedIn":"linkedin.com/in/owner","gitHub":"https://github.com/owner",
				"portfolio":"javascript:alert(1)"}}}""", OWNER);
	}

	@Test
	void needsASessionAndACsrfToken() throws Exception {
		mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
		mockMvc.perform(json(put(PATH), details("")).with(user(OWNER))).andExpect(status().isForbidden());
	}

	@Test
	void offersWhatTheConfirmedCvSaysWithoutSavingIt() throws Exception {
		mockMvc.perform(get(PATH).with(user(OWNER))).andExpect(status().isOk())
				.andExpect(jsonPath("$.details.phone").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.details.workCountries").isEmpty())
				.andExpect(jsonPath("$.fromCv.phone").value("+91 90000 00001"))
				.andExpect(jsonPath("$.fromCv.linkedinUrl").value("https://linkedin.com/in/owner"))
				.andExpect(jsonPath("$.fromCv.portfolioUrl").value(Matchers.nullValue()));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM application_answers", Integer.class)).isZero();
	}

	@Test
	void savesClearsAndChecksTheUsualAnswers() throws Exception {
		save(OWNER, """
				{"phone":" +91 90000 00002 ","linkedinUrl":"linkedin.com/in/me","noticePeriod":"30 days","expectedPay":"8 LPA",
				"workCountries":["India","india"," Nepal "],"willingToRelocate":false}""").andExpect(status().isOk())
				.andExpect(jsonPath("$.details.phone").value("+91 90000 00002"))
				.andExpect(jsonPath("$.details.linkedinUrl").value("https://linkedin.com/in/me"))
				.andExpect(jsonPath("$.details.workCountries").value(Matchers.contains("India", "Nepal")))
				.andExpect(jsonPath("$.details.willingToRelocate").value(false));
		save(OWNER, details("\"phone\":\" \",")).andExpect(status().isOk())
				.andExpect(jsonPath("$.details.phone").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.details.noticePeriod").value(Matchers.nullValue()))
				.andExpect(jsonPath("$.details.willingToRelocate").value(Matchers.nullValue()));

		save(OWNER, details("\"phone\":\"call me\",")).andExpect(status().isBadRequest());
		save(OWNER, details("\"linkedinUrl\":\"https://example.com/in/me\",")).andExpect(status().isBadRequest());
		save(OWNER, details("\"portfolioUrl\":\"javascript:alert(1)\",")).andExpect(status().isBadRequest());
		save(OWNER, "{\"workCountries\":null}").andExpect(status().isBadRequest());
	}

	@Test
	void keepsOneAnswerPerQuestionAndRefusesPersonalOnes() throws Exception {
		answer(OWNER, "How did you hear about us?", "From a friend").andExpect(status().isOk());
		answer(OWNER, "How did you hear about us *", "Pentalamp").andExpect(status().isOk());
		mockMvc.perform(get(PATH).with(user(OWNER))).andExpect(jsonPath("$.saved.length()").value(1))
				.andExpect(jsonPath("$.saved[0].answer").value("Pentalamp"));

		answer(OWNER, "What is your gender?", "x").andExpect(status().isBadRequest());
		answer(OWNER, "???", "x").andExpect(status().isBadRequest());
		answer(OWNER, "Why us?", "  ").andExpect(status().isBadRequest());

		jdbc.update("INSERT INTO saved_answers(id,user_id,question,question_key,answer) SELECT gen_random_uuid(), u.id, 'q'||n, "
				+ "'q'||n, 'a' FROM users u, generate_series(1,99) n WHERE u.email=?", OWNER);
		answer(OWNER, "One more?", "x").andExpect(status().isConflict());
		answer(OWNER, "How did you hear about us?", "Changed").andExpect(status().isOk());
	}

	@Test
	void anotherAccountSeesNothingAndExportAndDeletionCoverEverything() throws Exception {
		save(LEAVING, details("\"expectedPay\":\"8 LPA\",")).andExpect(status().isOk());
		answer(LEAVING, "Why this role?", "I like Java").andExpect(status().isOk());
		String id = jdbc.queryForObject("SELECT id::text FROM saved_answers", String.class);

		mockMvc.perform(get(PATH).with(user(OTHER))).andExpect(jsonPath("$.saved").isEmpty())
				.andExpect(jsonPath("$.details.expectedPay").value(Matchers.nullValue()));
		mockMvc.perform(delete(PATH + "/saved/" + id).with(user(OTHER)).with(csrf())).andExpect(status().isNotFound());
		var export = accounts.export(LEAVING);
		assertThat(export.get("applicationAnswers").toString()).contains("8 LPA");
		assertThat(export.get("savedAnswers").toString()).contains("I like Java");
		assertThat(accounts.export(OTHER).get("savedAnswers")).isEmpty();

		mockMvc.perform(delete(PATH + "/saved/" + id).with(user(LEAVING)).with(csrf())).andExpect(status().isNoContent());
		answer(LEAVING, "Why this role?", "Again").andExpect(status().isOk());
		accounts.delete(LEAVING, LEAVING);
		assertThat(jdbc.queryForObject("SELECT (SELECT count(*) FROM saved_answers) + (SELECT count(*) FROM application_answers)",
				Integer.class)).isZero();
	}

	private static String details(String fields) {
		return "{" + fields + "\"workCountries\":[]}";
	}

	private ResultActions save(String account, String body) throws Exception {
		return mockMvc.perform(json(put(PATH), body).with(user(account)).with(csrf()));
	}

	private ResultActions answer(String account, String question, String answer) throws Exception {
		return mockMvc.perform(json(post(PATH + "/saved"), "{\"question\":\"" + question + "\",\"answer\":\"" + answer + "\"}")
				.with(user(account)).with(csrf()));
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
		return request.contentType(MediaType.APPLICATION_JSON).content(body);
	}
}
