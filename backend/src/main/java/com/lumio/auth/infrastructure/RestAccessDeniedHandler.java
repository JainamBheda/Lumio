package com.lumio.auth.infrastructure;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import com.lumio.common.error.ErrorCodes;
import com.lumio.common.web.ApiProblemFactory;
import com.lumio.common.web.ProblemResponseWriter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Returns the standard problem response when access is denied. */
@Component
public final class RestAccessDeniedHandler implements AccessDeniedHandler {

	private final ProblemResponseWriter problemWriter;

	public RestAccessDeniedHandler(ProblemResponseWriter problemWriter) {
		this.problemWriter = problemWriter;
	}

	@Override
	public void handle(HttpServletRequest request, HttpServletResponse response,
			AccessDeniedException exception) throws IOException {
		problemWriter.write(response, ApiProblemFactory.create(HttpStatus.FORBIDDEN, ErrorCodes.FORBIDDEN,
				"Forbidden", "You do not have access to this resource.", List.of()));
	}

}
