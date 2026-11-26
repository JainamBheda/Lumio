package com.lumio.profile;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class CandidateProfileApiIntegrationIT {
	private static final String OWNER = "profile.owner@example.com";
	private static final String OTHER = "profile.other@example.com";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;

	@BeforeEach
	void reset() {
		jdbc.update("DELETE FROM users");
		jdbc.update("INSERT INTO users (email) VALUES (?), (?)", OWNER, OTHER);
	}

	@Test
	void profileRequiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/v1/profile/me"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void browserCanPreflightProfileSave() throws Exception {
		mockMvc.perform(options("/api/v1/profile/me")
					.header("Origin", "http://localhost:3000")
					.header("Access-Control-Request-Method", "PUT"))
				.andExpect(status().isOk())
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
						.string("Access-Control-Allow-Methods", org.hamcrest.Matchers.containsString("PUT")));
	}

	@Test
	void saveAndResumeAreScopedToTheAuthenticatedOwnerAndCalculateCompleteness() throws Exception {
		mockMvc.perform(get("/api/v1/profile/me").with(user(OWNER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.complete").value(false))
				.andExpect(jsonPath("$.savedStep").value(0))
				.andExpect(jsonPath("$.completenessPercent").value(0));

		String request = """
				{"fullName":"Taylor Candidate","graduationYear":2025,"degree":"BSc",\
				"fieldOfStudy":"Computing","institution":null,"location":null,\
				"targetRoles":["Engineer"],"employmentTypes":["FULL_TIME"],\
				"experienceBand":"ENTRY","preferredWorkModes":["REMOTE"],"savedStep":2}
				""";
		mockMvc.perform(put("/api/v1/profile/me").with(user(OWNER)).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.complete").value(true))
				.andExpect(jsonPath("$.completenessPercent").value(100))
				.andExpect(jsonPath("$.institution").value(org.hamcrest.Matchers.nullValue()));

		mockMvc.perform(get("/api/v1/profile/me").with(user(OTHER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.complete").value(false))
				.andExpect(jsonPath("$.fullName").doesNotExist());
	}

	@Test
	void invalidEnumsAndOutOfRangeGraduationYearAreRejected() throws Exception {
		String request = """
				{"graduationYear":2200,"targetRoles":[" "],"employmentTypes":["VOLUNTEER"],"preferredWorkModes":["ANYWHERE"],"savedStep":0}
				""";
		mockMvc.perform(put("/api/v1/profile/me").with(user(OWNER)).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void blankOptionalExperienceIsRejectedButNullAllowsSavingDraftProgress() throws Exception {
		String invalid = """
				{"fullName":"Taylor Candidate","graduationYear":2025,"degree":"BSc",\
				"fieldOfStudy":"Computing","targetRoles":[],"employmentTypes":[],\
				"experienceBand":"","preferredWorkModes":[],"savedStep":1}
				""";
		mockMvc.perform(put("/api/v1/profile/me").with(user(OWNER)).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(invalid))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.violations[0].field").value("experienceBand"))
				.andExpect(jsonPath("$.violations[0].code").value("Pattern"))
				.andExpect(jsonPath("$.detail").value("Request validation failed."));

		String draft = invalid.replace("\"experienceBand\":\"\"", "\"experienceBand\":null");
		mockMvc.perform(put("/api/v1/profile/me").with(user(OWNER)).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content(draft))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.savedStep").value(1))
				.andExpect(jsonPath("$.experienceBand").doesNotExist());
	}
}
