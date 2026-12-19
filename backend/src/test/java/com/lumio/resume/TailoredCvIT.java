package com.lumio.resume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Base64;
import java.util.UUID;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.jobs.api.CandidateJobsService;

import tools.jackson.databind.ObjectMapper;

/** A CV ordered for one listing: built from confirmed facts, for the listing's own viewer, and never stored. */
@SpringBootTest(properties = {"lumio.extension.enabled=true", "lumio.tasks.workers=0"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class TailoredCvIT {

	private static final String PATH = "/api/v1/resume/me/tailored";
	private static final String OWNER = "owner@example.com";
	private static final String OTHER = "other@example.com";
	private static final String LEVER = "https://jobs.lever.co/acme/29f8892c-e0fe-4bb0-a1c1-5c19be4698e9";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private CandidateJobsService jobs;
	@Autowired private ObjectMapper mapper;

	private UUID job;

	@BeforeEach
	void listing() {
		jdbc.execute("TRUNCATE jobs, users, companies CASCADE");
		jdbc.update("INSERT INTO users (email) VALUES (?), (?)", OWNER, OTHER);
		job = jobs.importJob(OWNER, new CandidateJobsService.JobImportRequest(LEVER, "Java Developer", "Acme", "Pune",
				"FULL_TIME", "ONSITE", "Requirements: Java and Kafka are required.")).id();
	}

	private void confirm(String email, String name) {
		jdbc.update("INSERT INTO candidate_profiles(user_id, full_name, verified_resume_facts) SELECT id, ?, ?::jsonb FROM users WHERE email=?",
				name, "{\"schemaVersion\":\"1.0.0\",\"data\":{\"identity\":{\"fullName\":\"" + name + "\",\"email\":\"" + email
						+ "\"},\"skills\":[\"CSS\",\"Java\"],\"experience\":[{\"company\":\"Beta Labs\",\"designation\":\"Developer\","
						+ "\"responsibilities\":[\"Wrote pages\",\"Built services in Java\"]}]}}", email);
	}

	@Test
	void showsAndPrintsTheCvInTheListingsOrder() throws Exception {
		confirm(OWNER, "Asha Rao");
		mockMvc.perform(get(PATH).param("jobId", job.toString()).with(user(OWNER))).andExpect(status().isOk())
				.andExpect(jsonPath("$.confirmed").value(true)).andExpect(jsonPath("$.jobTitle").value("Java Developer"))
				.andExpect(jsonPath("$.sections[0].lines[0]").value("Java, CSS"))
				.andExpect(jsonPath("$.sections[1].entries[0].bullets[0]").value("Built services in Java"))
				.andExpect(jsonPath("$.cv.missing[0]").value("Kafka"));

		byte[] pdf = mockMvc.perform(get(PATH + "/file").param("jobId", job.toString()).param("format", "PDF").with(user(OWNER)))
				.andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF))
				.andExpect(header().string("Content-Disposition", containsString("Asha%20Rao%20-%20Java%20Developer%20-%20Acme.pdf")))
				.andExpect(header().string("Cache-Control", containsString("no-store")))
				.andReturn().getResponse().getContentAsByteArray();
		try (var document = Loader.loadPDF(pdf)) {
			assertThat(new PDFTextStripper().getText(document)).contains("Java, CSS").doesNotContain("Kafka");
		}
		mockMvc.perform(get(PATH + "/file").param("jobId", job.toString()).param("format", "DOCX").with(user(OWNER)))
				.andExpect(status().isOk());
		mockMvc.perform(get(PATH + "/file").param("jobId", job.toString()).param("format", "EXE").with(user(OWNER)))
				.andExpect(status().isBadRequest());
	}

	@Test
	void needsASessionConfirmedFactsAndAListingTheCandidateMaySee() throws Exception {
		mockMvc.perform(get(PATH).param("jobId", job.toString())).andExpect(status().isUnauthorized());
		mockMvc.perform(get(PATH).param("jobId", job.toString()).with(user(OWNER))).andExpect(status().isOk())
				.andExpect(jsonPath("$.confirmed").value(false)).andExpect(jsonPath("$.cv").value(nullValue()));
		mockMvc.perform(get(PATH + "/file").param("jobId", job.toString()).param("format", "PDF").with(user(OWNER)))
				.andExpect(status().isConflict());

		confirm(OTHER, "Other Person");
		mockMvc.perform(get(PATH).param("jobId", job.toString()).with(user(OTHER))).andExpect(status().isNotFound());
		mockMvc.perform(get(PATH + "/file").param("jobId", job.toString()).param("format", "PDF").with(user(OTHER)))
				.andExpect(status().isNotFound());
		mockMvc.perform(get(PATH).param("jobId", UUID.randomUUID().toString()).with(user(OTHER))).andExpect(status().isNotFound());
	}

	@Test
	void theExtensionCanAttachItForAListingItKnows() throws Exception {
		String key = key(OWNER);
		String form = "{\"pageUrl\":\"" + LEVER + "/apply\"}";
		mockMvc.perform(post("/api/v1/extension/form").header("Authorization", "Bearer " + key).contentType(MediaType.APPLICATION_JSON)
				.content(form)).andExpect(jsonPath("$.job.id").value(job.toString())).andExpect(jsonPath("$.tailoredCv").value(false));
		confirm(OWNER, "Asha Rao");
		mockMvc.perform(post("/api/v1/extension/form").header("Authorization", "Bearer " + key).contentType(MediaType.APPLICATION_JSON)
				.content(form)).andExpect(jsonPath("$.tailoredCv").value(true)).andExpect(jsonPath("$.cv").value(nullValue()));

		String body = mockMvc.perform(get("/api/v1/extension/cv").param("jobId", job.toString()).header("Authorization", "Bearer " + key))
				.andExpect(status().isOk()).andExpect(jsonPath("$.filename").value("Asha Rao - Java Developer - Acme.pdf"))
				.andReturn().getResponse().getContentAsString();
		try (var document = Loader.loadPDF(Base64.getDecoder().decode(mapper.readTree(body).path("base64").asString()))) {
			assertThat(new PDFTextStripper().getText(document)).contains("Asha Rao", "Java, CSS");
		}
		mockMvc.perform(get("/api/v1/extension/cv").param("jobId", job.toString()).header("Authorization", "Bearer " + key(OTHER)))
				.andExpect(status().isNotFound());
	}

	private String key(String account) throws Exception {
		return mapper.readTree(mockMvc.perform(post("/api/v1/extension-key").with(user(account)).with(csrf())).andReturn()
				.getResponse().getContentAsString()).path("key").asString();
	}
}
