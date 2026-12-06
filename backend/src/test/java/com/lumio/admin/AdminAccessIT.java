package com.lumio.admin;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = "lumio.admin-emails=operator@example.com, Workspace@Example.com")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class AdminAccessIT {

	private static final String SOURCES = "/api/v1/admin/job-sources";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void sourceManagementIsLimitedToAllowlistedOperators() throws Exception {
		mockMvc.perform(get(SOURCES)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(SOURCES).with(user("candidate@example.com"))).andExpect(status().isForbidden());
		mockMvc.perform(get(SOURCES + "/overview").with(user("candidate@example.com"))).andExpect(status().isForbidden());
		mockMvc.perform(post(SOURCES + "/import-registry").with(user("candidate@example.com")).with(csrf()))
				.andExpect(status().isForbidden());
		mockMvc.perform(post(SOURCES).with(user("candidate@example.com")).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
		mockMvc.perform(post(SOURCES + "/import-registry").with(user("operator@example.com")))
				.andExpect(status().isForbidden());

		// An allowlisted address that was only typed into the sign-up form is not enough.
		jdbc.update("INSERT INTO users (email) VALUES ('operator@example.com')");
		mockMvc.perform(get(SOURCES).with(user("operator@example.com"))).andExpect(status().isForbidden());
		jdbc.update("UPDATE users SET email_verified_at = now() WHERE email = 'operator@example.com'");

		mockMvc.perform(get(SOURCES).with(user("operator@example.com"))).andExpect(status().isOk());
		mockMvc.perform(get(SOURCES + "/overview").with(user("operator@example.com"))).andExpect(status().isOk());
		mockMvc.perform(post(SOURCES).with(user("operator@example.com")).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"provider\":\"LINKEDIN\"}"))
				.andExpect(status().isBadRequest());
		mockMvc.perform(get(SOURCES + "/ingestion-runs?size=1000").with(user("operator@example.com")))
				.andExpect(status().isBadRequest());
	}

	/** Everything the admin page loads must answer an operator, with or without AI usage recorded. */
	@Test
	void adminWorkspaceLoadsForAnOperator() throws Exception {
		jdbc.update("INSERT INTO users (email, email_verified_at) VALUES ('workspace@example.com', now())");
		var operator = user("workspace@example.com");
		try {
			// Before any AI call the totals are all zero.
			mockMvc.perform(get("/api/v1/admin/metrics").with(operator)).andExpect(status().isOk())
					.andExpect(jsonPath("$.aiCalls").value(0)).andExpect(jsonPath("$.aiEstimatedCost").value(0));
			jdbc.update("INSERT INTO ai_usage (id, user_id, provider, model, feature, prompt_version, input_tokens, "
					+ "output_tokens, estimated_cost) SELECT gen_random_uuid(), id, 'groq', 'test-model', 'outreach', 'v1', "
					+ "120, 30, 0.0125 FROM users WHERE email = 'workspace@example.com'");
			mockMvc.perform(get("/api/v1/admin/metrics").with(operator)).andExpect(status().isOk())
					.andExpect(jsonPath("$.aiCalls").value(1)).andExpect(jsonPath("$.aiInputTokens").value(120))
					.andExpect(jsonPath("$.aiOutputTokens").value(30)).andExpect(jsonPath("$.aiEstimatedCost").value(0.0125));
			for (String path : List.of("/api/v1/admin/metrics/events", SOURCES + "/needs-review", SOURCES + "/overview",
					SOURCES + "/ingestion-runs", "/api/v1/admin/job-reports", "/api/v1/contacts/admin/reports")) {
				mockMvc.perform(get(path).with(operator)).andExpect(status().isOk());
			}
		}
		finally {
			jdbc.update("DELETE FROM ai_usage");
			jdbc.update("DELETE FROM users WHERE email = 'workspace@example.com'");
		}
	}

	/** A signed-in candidate is refused by the security chain itself, before any admin controller runs. */
	@Test
	void candidatesCannotReachAnyAdminEndpoint() throws Exception {
		jdbc.update("INSERT INTO users (email, email_verified_at) VALUES ('student@example.com', now())");
		var candidate = user("student@example.com");
		try {
			for (String path : List.of("/api/v1/admin/metrics", "/api/v1/admin/metrics/events", SOURCES,
					SOURCES + "/overview", SOURCES + "/needs-review", SOURCES + "/ingestion-runs",
					"/api/v1/admin/job-reports", "/api/v1/admin/does-not-exist", "/api/v1/contacts/admin/reports")) {
				mockMvc.perform(get(path).with(candidate)).andExpect(status().isForbidden());
			}
			mockMvc.perform(post(SOURCES + "/" + java.util.UUID.randomUUID() + "/sync").with(candidate).with(csrf()))
					.andExpect(status().isForbidden());
			mockMvc.perform(post("/api/v1/contacts/admin").with(candidate).with(csrf())
					.contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
			// The session endpoint tells the app not to show the admin section.
			mockMvc.perform(get("/api/v1/auth/me").with(candidate)).andExpect(status().isOk())
					.andExpect(jsonPath("$.admin").value(false));
		}
		finally {
			jdbc.update("DELETE FROM users WHERE email = 'student@example.com'");
		}
	}
}
