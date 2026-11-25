package com.lumio.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

class ApiExceptionHandlerTest {

	@Test
	void unexpectedErrorsDoNotEchoExceptionText() {
		ProblemDetail problem = new ApiExceptionHandler()
				.handleUnexpected(new IllegalStateException("resume text and database password"));

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
		assertThat(problem.getDetail()).isEqualTo("The request could not be completed.");
		assertThat(problem.getDetail()).doesNotContain("resume");
		assertThat(problem.getDetail()).doesNotContain("password");
	}

}
