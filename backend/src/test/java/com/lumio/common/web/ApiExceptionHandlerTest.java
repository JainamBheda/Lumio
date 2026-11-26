package com.lumio.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ApiValidationException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.common.error.FieldViolation;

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

	@Test
	void expectedApiErrorsKeepTheirSafeDetail() {
		ApiException exception = new ApiException(409, ErrorCodes.CONFLICT, "Conflict",
				"The application is already at this stage.");

		ProblemDetail problem = new ApiExceptionHandler().handleApiException(exception);

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
		assertThat(problem.getProperties().get("code")).isEqualTo(ErrorCodes.CONFLICT);
		assertThat(problem.getDetail()).isEqualTo("The application is already at this stage.");
	}

	@Test
	void validationFailuresExposeOnlyFixedFieldDetails() {
		ApiValidationException exception = new ApiValidationException(java.util.List.of(
				new FieldViolation("password", "PASSWORD_POLICY", "Use a stronger password.")));

		ProblemDetail problem = new ApiExceptionHandler().handleApiValidation(exception);

		assertThat(problem.getStatus()).isEqualTo(400);
		assertThat(problem.getDetail()).isEqualTo("Request validation failed.");
		assertThat(problem.getProperties().get("code")).isEqualTo(ErrorCodes.VALIDATION_FAILED);
		assertThat(problem.getProperties().get("violations")).asList().hasSize(1);
	}

	@Test
	void unexpectedErrorsUseTheStandardEnvelope() {
		ProblemDetail problem = new ApiExceptionHandler().handleUnexpected(new RuntimeException("ignored"));

		assertThat(problem.getTitle()).isEqualTo("Unexpected error");
		assertThat(problem.getType().toString()).endsWith("/unexpected-error");
		assertThat(problem.getProperties().get("code")).isEqualTo(ErrorCodes.UNEXPECTED_ERROR);
		assertThat(problem.getProperties().get("traceId")).asString().isNotBlank();
		assertThat(problem.getProperties()).doesNotContainKey("violations");
	}

}
