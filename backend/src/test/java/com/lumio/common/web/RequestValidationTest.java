package com.lumio.common.web;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.lumio.auth.api.AuthService;
import com.lumio.auth.api.AuthSessionService;
import com.lumio.auth.api.GoogleOidcLinkService;
import com.lumio.auth.infrastructure.AuthRateLimitProperties;
import com.lumio.auth.infrastructure.InMemoryAuthRateLimiter;
import com.lumio.common.error.ErrorCodes;
import com.lumio.profile.api.CandidateProfileService;
import com.lumio.resume.api.ResumeManagementService;
import com.lumio.resume.api.ResumeStructuredExtractionService;
import com.lumio.jobs.api.CandidateJobsService;
import com.lumio.applications.api.ApplicationService;
import com.lumio.outreach.api.OutreachDraftService;
import com.lumio.resume.api.ResumeReadinessService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = RequestValidationTest.TestController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({ApiExceptionHandler.class, RequestValidationTest.TestController.class})
class RequestValidationTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AuthService authService;

	@MockitoBean
	private AuthSessionService authSessionService;

	@MockitoBean
	private GoogleOidcLinkService googleOidcLinkService;

	@MockitoBean
	private CsrfTokenRepository csrfTokenRepository;

	@MockitoBean
	private AuthRateLimitProperties authRateLimitProperties;

	@MockitoBean
	private InMemoryAuthRateLimiter authRateLimiter;

	@MockitoBean
	private CandidateProfileService candidateProfileService;

	@MockitoBean
	private ResumeManagementService resumeManagementService;

	@MockitoBean
	private ResumeStructuredExtractionService resumeStructuredExtractionService;

	@MockitoBean
	private CandidateJobsService candidateJobsService;

	@MockitoBean
	private ApplicationService applicationService;

	@MockitoBean
	private OutreachDraftService outreachDraftService;

	@MockitoBean
	private ResumeReadinessService resumeReadinessService;

	@MockitoBean
	private ProblemResponseWriter problemResponseWriter;

	@Test
	void invalidBodyReturnsProblemWithFieldViolations() throws Exception {
		mockMvc.perform(post("/test/requests")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"\",\"email\":\"not-an-email\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.valueOf("application/problem+json")))
				.andExpect(jsonPath("$.code").value(ErrorCodes.VALIDATION_FAILED))
				.andExpect(jsonPath("$.detail").value("Request validation failed."))
				.andExpect(jsonPath("$.traceId").isNotEmpty())
				.andExpect(jsonPath("$.violations.length()").value(2))
				.andExpect(content().string(not(containsString("not-an-email"))));
	}

	@Test
	void validBodySucceeds() throws Exception {
		mockMvc.perform(post("/test/requests")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"Aarav\",\"email\":\"aarav@example.com\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("ok"));
	}

	@Test
	void malformedJsonReturnsFixedProblem() throws Exception {
		mockMvc.perform(post("/test/requests")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value(ErrorCodes.MALFORMED_REQUEST))
				.andExpect(jsonPath("$.detail").value("The request body is missing or cannot be read."));
	}

	@RestController
	public static class TestController {

		@PostMapping("/test/requests")
		Map<String, String> create(@Valid @RequestBody TestRequest request) {
			return Map.of("status", "ok");
		}

	}

	public record TestRequest(@NotBlank String name, @Email String email) {
	}

}
