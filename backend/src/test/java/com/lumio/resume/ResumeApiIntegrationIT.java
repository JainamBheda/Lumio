package com.lumio.resume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.lumio.common.error.ErrorCodes;
import com.lumio.resume.infrastructure.ResumeStorageCleanupService;
import com.lumio.resume.infrastructure.ResumeUploadRateLimiter;

/** Authenticated ownership and file lifecycle against PostgreSQL and private local storage. */
@SpringBootTest(properties = "lumio.resume.upload-limit=2")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class ResumeApiIntegrationIT {
	private static final String OWNER = "resume.owner@example.com";
	private static final String OTHER = "resume.other@example.com";
	private static final String PDF_MIME = "application/pdf";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	@Autowired private MockMvc mockMvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private ResumeStorageCleanupService cleanup;
	@Autowired private ResumeUploadRateLimiter rateLimiter;

	@BeforeEach
	void reset() {
		jdbc.update("DELETE FROM users");
		cleanup.processDue();
		jdbc.update("INSERT INTO users (email) VALUES (?), (?)", OWNER, OTHER);
		rateLimiter.clear();
	}

	@Test
	void resumeEndpointsRequireAuthenticationAndCsrfForMutations() throws Exception {
		mockMvc.perform(get("/api/v1/resume/me")).andExpect(status().isUnauthorized());
		mockMvc.perform(multipart("/api/v1/resume/me").file(pdf("resume.pdf")).with(csrf()))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(delete("/api/v1/resume/me").with(user(OWNER)))
				.andExpect(status().isForbidden());
	}

	@Test
	void supportsPrivateUploadDownloadReplaceAndDeleteForTheOwnerOnly() throws Exception {
		MockMultipartFile firstFile = pdf("first resume.pdf");
		mockMvc.perform(multipart("/api/v1/resume/me").file(firstFile).with(user(OWNER)).with(csrf()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.originalFilename").value("first resume.pdf"))
				.andExpect(jsonPath("$.malwareScanStatus").value("NOT_CONFIGURED"));

		mockMvc.perform(get("/api/v1/resume/me").with(user(OWNER)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.fileExtension").value("pdf"));
		mockMvc.perform(get("/api/v1/resume/me/download").with(user(OWNER)))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "private, no-store"))
				.andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("first%20resume.pdf")))
				.andExpect(result -> assertThat(result.getResponse().getContentAsByteArray())
						.startsWith(new byte[] {'%', 'P', 'D', 'F', '-'}));

		mockMvc.perform(get("/api/v1/resume/me").with(user(OTHER)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value(ErrorCodes.RESUME_NOT_FOUND));
		mockMvc.perform(get("/api/v1/resume/me/download").with(user(OTHER)))
				.andExpect(status().isNotFound());
		mockMvc.perform(delete("/api/v1/resume/me").with(user(OTHER)).with(csrf()))
				.andExpect(status().isNotFound());

		MockMultipartFile replacement = pdf("updated.pdf");
		mockMvc.perform(multipartPut("/api/v1/resume/me", replacement).with(user(OWNER)).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.originalFilename").value("updated.pdf"));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM resume_storage_cleanup", Integer.class)).isZero();

		mockMvc.perform(delete("/api/v1/resume/me").with(user(OWNER)).with(csrf()))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/v1/resume/me").with(user(OWNER)))
				.andExpect(status().isNotFound());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM resume_storage_cleanup", Integer.class)).isZero();
	}

	@Test
	void rejectsBadFilesAndLimitsUploadsPerAccount() throws Exception {
		MockMultipartFile fakePdf = new MockMultipartFile("file", "resume.pdf", PDF_MIME,
				"not a PDF".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		for (int attempt = 0; attempt < 2; attempt++) {
			mockMvc.perform(multipart("/api/v1/resume/me").file(fakePdf).with(user(OWNER)).with(csrf()))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value(ErrorCodes.INVALID_RESUME_FILE));
		}
		mockMvc.perform(multipart("/api/v1/resume/me").file(fakePdf).with(user(OWNER)).with(csrf()))
				.andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value(ErrorCodes.RATE_LIMITED));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM resumes", Integer.class)).isZero();
	}

	private static MockMultipartHttpServletRequestBuilder multipartPut(String path, MockMultipartFile file) {
		return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path)
				.file(file).with(request -> { request.setMethod("PUT"); return request; });
	}

	private static MockMultipartFile pdf(String filename) throws Exception {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			document.addPage(new PDPage());
			document.save(output);
			return new MockMultipartFile("file", filename, PDF_MIME, output.toByteArray());
		}
	}
}
