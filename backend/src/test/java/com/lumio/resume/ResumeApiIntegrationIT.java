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
import java.util.UUID;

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
import com.lumio.resume.api.ResumeTextExtractionService;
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
	@Autowired private ResumeTextExtractionService extraction;

	@BeforeEach
	void reset() {
		jdbc.update("DELETE FROM resume_upload_intents");
		jdbc.update("DELETE FROM users");
		cleanup.processDue();
		jdbc.update("INSERT INTO users (email) VALUES (?), (?)", OWNER, OTHER);
		rateLimiter.clear();
	}

	@Test
	void resumeEndpointsRequireAuthenticationAndCsrfForMutations() throws Exception {
		mockMvc.perform(get("/api/v1/resume/me")).andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/v1/resume/me/extraction")).andExpect(status().isUnauthorized());
		mockMvc.perform(multipart("/api/v1/resume/me").file(pdf("resume.pdf")).with(csrf()))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(delete("/api/v1/resume/me").with(user(OWNER)))
				.andExpect(status().isForbidden());
	}

	@Test
	void extractionReviewIsOwnerScopedIdempotentAndOnlyConfirmationPromotesFacts() throws Exception {
		mockMvc.perform(multipart("/api/v1/resume/me").file(pdf("owner.pdf", "Jordan Example jordan@example.com"))
					.with(user(OWNER)).with(csrf())).andExpect(status().isCreated());
		mockMvc.perform(multipart("/api/v1/resume/me").file(pdf("other.pdf", "Other Candidate other@example.com"))
					.with(user(OTHER)).with(csrf())).andExpect(status().isCreated());
		mockMvc.perform(get("/api/v1/resume/me/extraction").with(user(OWNER)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.schemaVersion").value("1.0.0"))
				.andExpect(jsonPath("$.reviewStatus").value("PENDING_REVIEW"))
				.andExpect(jsonPath("$.extractedData.identity.email.evidenceSnippet").value("Jordan Example jordan@example.com"));
		String ownerResumeId = jdbc.queryForObject("SELECT id FROM resumes WHERE user_id = (SELECT id FROM users WHERE email = ?)", UUID.class, OWNER).toString();
		mockMvc.perform(get("/api/v1/resume/me/extraction").with(user(OTHER)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.resumeId").value(org.hamcrest.Matchers.not(ownerResumeId)));

		String reviewed = """
				{"reviewData":{"identity":{"fullName":"Jordan Corrected","email":"jordan@example.com","phone":null,"location":null,"linkedIn":null,"gitHub":null,"portfolio":null,"otherProfessionalLinks":[]},"education":[],"experience":[],"projects":[],"skills":[],"certifications":[],"achievements":[]}}
				""";
		mockMvc.perform(put("/api/v1/resume/me/extraction/review").with(user(OWNER)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(reviewed))
				.andExpect(status().isOk()).andExpect(jsonPath("$.reviewStatus").value("IN_REVIEW"))
				.andExpect(jsonPath("$.extractedData.identity.email.normalizedValue").value("jordan@example.com"));
		mockMvc.perform(get("/api/v1/profile/me/resume-facts").with(user(OWNER))).andExpect(status().isOk())
				.andExpect(jsonPath("$.data").doesNotExist());
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
				.post("/api/v1/resume/me/extraction/confirm").with(user(OWNER)).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.reviewStatus").value("CONFIRMED"));
		mockMvc.perform(get("/api/v1/profile/me/resume-facts").with(user(OWNER)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.data.identity.fullName").value("Jordan Corrected"));
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
				.post("/api/v1/resume/me/extraction/confirm").with(user(OWNER)).with(csrf()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.reviewStatus").value("CONFIRMED"));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM resume_extractions", Integer.class)).isEqualTo(2);
	}

	@Test
	void aConfirmedResumeIsCorrectedSuggestedForAndPrintedByItsOwnerOnly() throws Exception {
		String details = """
				{"reviewData":{"identity":{"fullName":"Jordan %s","headline":"Developer","summary":null,"email":%s},"education":[],"experience":[{"company":"Acme","designation":"Developer","responsibilities":["Responsible for developing services in order to cut costs"]}],"projects":[],"skills":["Javascript"],"certifications":[],"achievements":[]}}
				""";
		String base = "/api/v1/resume/me/extraction";
		mockMvc.perform(multipart("/api/v1/resume/me").file(pdf("owner.pdf", "Jordan Example jordan@example.com"))
				.with(user(OWNER)).with(csrf())).andExpect(status().isCreated());
		mockMvc.perform(get(base).with(user(OWNER))).andExpect(status().isOk());
		var correct = put(base + "/confirmed").contentType(MediaType.APPLICATION_JSON);

		// Nothing is confirmed yet, so there is nothing to correct or print.
		mockMvc.perform(put(base + "/confirmed").contentType(MediaType.APPLICATION_JSON).content(details.formatted("Early", "null"))
				.with(user(OWNER)).with(csrf())).andExpect(status().isConflict());
		mockMvc.perform(get("/api/v1/resume/me/designed/file").param("format", "PDF").with(user(OWNER))).andExpect(status().isConflict());

		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(base + "/confirm")
				.with(user(OWNER)).with(csrf())).andExpect(status().isOk());
		mockMvc.perform(put(base + "/confirmed").contentType(MediaType.APPLICATION_JSON).content(details.formatted("Corrected", "null"))
				.with(user(OWNER)).with(csrf())).andExpect(status().isOk())
				.andExpect(jsonPath("$.reviewStatus").value("CONFIRMED"))
				.andExpect(jsonPath("$.confirmedData.identity.headline").value("Developer"));
		// A refused correction leaves the confirmed facts as they were.
		mockMvc.perform(put(base + "/confirmed").contentType(MediaType.APPLICATION_JSON).content(details.formatted("Broken", "\"not an email\""))
				.with(user(OWNER)).with(csrf())).andExpect(status().isBadRequest());
		mockMvc.perform(get("/api/v1/profile/me/resume-facts").with(user(OWNER)))
				.andExpect(jsonPath("$.data.identity.fullName").value("Jordan Corrected"));
		mockMvc.perform(get(base).with(user(OWNER))).andExpect(jsonPath("$.reviewStatus").value("CONFIRMED"));

		mockMvc.perform(get(base + "/suggestions").with(user(OWNER))).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].section").value("experience")).andExpect(jsonPath("$[0].field").value("responsibilities"))
				.andExpect(jsonPath("$[0].after").value("Developed services to cut costs"))
				.andExpect(jsonPath("$[1].section").value("skills")).andExpect(jsonPath("$[1].after").value("JavaScript"));

		byte[] file = mockMvc.perform(get("/api/v1/resume/me/designed/file").param("format", "PDF").param("layout", "CENTERED")
				.param("accent", "BLUE").with(user(OWNER))).andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "private, no-store"))
				.andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("Jordan%20Corrected%20-%20CV.pdf")))
				.andReturn().getResponse().getContentAsByteArray();
		assertThat(file).startsWith(new byte[] {'%', 'P', 'D', 'F', '-'});
		mockMvc.perform(get("/api/v1/resume/me/designed/file").param("format", "DOCX").with(user(OWNER))).andExpect(status().isOk());
		mockMvc.perform(get("/api/v1/resume/me/designed/file").param("format", "PDF").param("layout", "NEON").with(user(OWNER)))
				.andExpect(status().isBadRequest());

		for (String path : java.util.List.of(base + "/suggestions", "/api/v1/resume/me/designed/file?format=PDF")) {
			mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
		}
		mockMvc.perform(get(base + "/suggestions").with(user(OTHER))).andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/resume/me/designed/file").param("format", "PDF").with(user(OTHER))).andExpect(status().isConflict());
		mockMvc.perform(correct.content(details.formatted("Other", "null")).with(user(OTHER)).with(csrf())).andExpect(status().isNotFound());
		mockMvc.perform(put(base + "/confirmed").contentType(MediaType.APPLICATION_JSON).content(details.formatted("Forged", "null"))
				.with(user(OWNER))).andExpect(status().isForbidden());
	}

	@Test
	void onlyDraftsTheCandidateHasNotSavedAreParsedAgain() throws Exception {
		mockMvc.perform(multipart("/api/v1/resume/me").file(pdf("owner.pdf", "Jordan Example jordan@example.com"))
					.with(user(OWNER)).with(csrf())).andExpect(status().isCreated());
		var start = org.springframework.test.web.servlet.request.MockMvcRequestBuilders
				.post("/api/v1/resume/me/extraction").with(user(OWNER)).with(csrf());
		String emptied = "UPDATE resume_extractions SET extracted_data = jsonb_set(extracted_data, '{identity,email}', 'null'), "
				+ "review_data = jsonb_set(review_data, '{identity,email}', 'null')";

		jdbc.update(emptied);
		mockMvc.perform(start).andExpect(status().isOk())
				.andExpect(jsonPath("$.reviewData.identity.email").value("jordan@example.com"));

		String saved = """
				{"reviewData":{"identity":{"fullName":"Jordan Example","email":null,"phone":null,"location":null,"linkedIn":null,"gitHub":null,"portfolio":null,"otherProfessionalLinks":[]},"education":[],"experience":[],"projects":[],"skills":[],"certifications":[],"achievements":[]}}
				""";
		mockMvc.perform(put("/api/v1/resume/me/extraction/review").with(user(OWNER)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(saved)).andExpect(status().isOk());
		jdbc.update(emptied);
		mockMvc.perform(start).andExpect(status().isOk())
				.andExpect(jsonPath("$.reviewStatus").value("IN_REVIEW"))
				.andExpect(jsonPath("$.reviewData.identity.email").doesNotExist());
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
				.andExpect(jsonPath("$.fileExtension").value("pdf"))
				.andExpect(jsonPath("$.extractionStatus").value("MANUAL_REVIEW"))
				.andExpect(jsonPath("$.extractedText").doesNotExist());
		var download = mockMvc.perform(get("/api/v1/resume/me/download").with(user(OWNER))).andReturn();
		download.getAsyncResult();
		mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch(download))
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
	void extractionTextStaysPrivateAndReplacementClearsPreviousText() throws Exception {
		mockMvc.perform(multipart("/api/v1/resume/me").file(pdf("first.pdf", "EXPERIENCE Software Engineer with substantial product work"))
					.with(user(OWNER)).with(csrf()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.extractionStatus").value("COMPLETED"))
				.andExpect(jsonPath("$.extractedText").doesNotExist());
		String savedText = jdbc.queryForObject("SELECT extracted_text FROM resumes WHERE user_id = (SELECT id FROM users WHERE email = ?)",
				String.class, OWNER);
		assertThat(savedText).contains("Software Engineer");
		UUID resumeId = jdbc.queryForObject("SELECT id FROM resumes WHERE user_id = (SELECT id FROM users WHERE email = ?)",
				UUID.class, OWNER);
		String objectKey = jdbc.queryForObject("SELECT object_key FROM resumes WHERE id = ?", String.class, resumeId);
		extraction.process(jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, OWNER), resumeId,
				objectKey, "pdf", pdf("repeat.pdf").getBytes());
		assertThat(jdbc.queryForObject("SELECT extracted_text FROM resumes WHERE id = ?", String.class, resumeId))
				.isEqualTo(savedText);

		mockMvc.perform(multipartPut("/api/v1/resume/me", pdf("second.pdf")).with(user(OWNER)).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.extractionStatus").value("MANUAL_REVIEW"));
		assertThat(jdbc.queryForObject("SELECT extracted_text FROM resumes WHERE user_id = (SELECT id FROM users WHERE email = ?)",
				String.class, OWNER)).isNull();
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
		return pdf(filename, null);
	}

	private static MockMultipartFile pdf(String filename, String text) throws Exception {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			PDPage page = new PDPage();
			document.addPage(page);
			if (text != null) {
				try (org.apache.pdfbox.pdmodel.PDPageContentStream stream = new org.apache.pdfbox.pdmodel.PDPageContentStream(document, page)) {
					stream.beginText();
					stream.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(
							org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA), 12);
					stream.newLineAtOffset(50, 720);
					stream.showText(text);
					stream.endText();
				}
			}
			document.save(output);
			return new MockMultipartFile("file", filename, PDF_MIME, output.toByteArray());
		}
	}
}
