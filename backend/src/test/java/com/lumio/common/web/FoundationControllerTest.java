package com.lumio.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.web.csrf.CsrfTokenRepository;

import com.lumio.auth.api.AuthService;
import com.lumio.auth.api.AuthSessionService;
import com.lumio.auth.infrastructure.AuthRateLimitProperties;
import com.lumio.auth.infrastructure.InMemoryAuthRateLimiter;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.emptyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FoundationController.class)
@AutoConfigureMockMvc(addFilters = false)
class FoundationControllerTest {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AuthService authService;

	@MockitoBean
	private AuthSessionService authSessionService;

	@MockitoBean
	private CsrfTokenRepository csrfTokenRepository;

	@MockitoBean
	private AuthRateLimitProperties authRateLimitProperties;

	@MockitoBean
	private InMemoryAuthRateLimiter authRateLimiter;

	@MockitoBean
	private ProblemResponseWriter problemResponseWriter;

	@Test
	void healthReportsUp() throws Exception {
		mockMvc.perform(get("/api/v1/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("up"))
				.andExpect(jsonPath("$.service").value("lumio-backend"))
				.andExpect(jsonPath("$.version").value("v1"))
				.andExpect(header().string("X-Request-Id", not(emptyString())));
	}

	@Test
	void unknownRouteReturnsStandardProblem() throws Exception {
		mockMvc.perform(get("/api/v1/does-not-exist"))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.title").value("Not found"))
				.andExpect(jsonPath("$.traceId").isNotEmpty());
	}

}
