package com.lumio.common.web;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletResponse;

/** Writes the standard problem response from filters and security handlers. */
@Component
public class ProblemResponseWriter {

	private final ObjectMapper objectMapper;

	public ProblemResponseWriter(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public void write(HttpServletResponse response, ProblemDetail problem) throws IOException {
		int status = problem.getStatus();
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("type", problem.getType() == null ? "about:blank" : problem.getType().toString());
		body.put("title", problem.getTitle());
		body.put("status", status);
		body.put("detail", problem.getDetail());
		body.put("instance", problem.getInstance() == null ? null : problem.getInstance().toString());
		body.putAll(problem.getProperties());

		response.setStatus(status);
		response.setContentType("application/problem+json");
		response.setCharacterEncoding("UTF-8");
		objectMapper.writeValue(response.getOutputStream(), body);
	}

}
