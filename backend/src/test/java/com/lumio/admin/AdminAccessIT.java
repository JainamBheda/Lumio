package com.lumio.admin;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

@SpringBootTest(properties = "lumio.admin-emails=operator@example.com")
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
}
