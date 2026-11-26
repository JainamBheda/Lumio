package com.lumio.auth.infrastructure;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import com.lumio.common.error.ErrorCodes;
import com.lumio.common.web.ApiProblemFactory;
import com.lumio.common.web.ProblemResponseWriter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Returns the standard problem response when a session is missing. */
@Component
public final class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

	private final ProblemResponseWriter problemWriter;

	public RestAuthenticationEntryPoint(ProblemResponseWriter problemWriter) {
		this.problemWriter = problemWriter;
	}

	@Override
	public void commence(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException exception) throws IOException {
		problemWriter.write(response, ApiProblemFactory.create(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED,
				"Unauthorized", "Authentication is required.", List.of()));
	}

}
