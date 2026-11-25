package com.lumio.common.web;

import java.net.URI;
import java.util.List;
import java.util.Locale;

import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import com.lumio.common.error.FieldViolation;
import com.lumio.common.logging.RequestContext;

/**
 * Builds every API error with the same RFC 9457 shape and safe, fixed detail text.
 *
 * <p>Wire format: {@code type}, {@code title}, {@code status}, {@code detail},
 * {@code instance}, plus {@code code}, {@code traceId}, and optional
 * {@code violations}. Exception messages are never copied into the response.
 */
public final class ApiProblemFactory {

	private static final String ERROR_TYPE_BASE = "https://lumio.app/errors/";

	private ApiProblemFactory() {
	}

	/**
	 * Creates a standard problem response.
	 *
	 * @param status     HTTP status
	 * @param code       stable machine-readable code
	 * @param title      short human-readable title
	 * @param detail     fixed client-safe explanation
	 * @param violations field-level problems, may be empty
	 * @return problem detail for Spring MVC to serialize
	 */
	public static ProblemDetail create(HttpStatus status, String code, String title, String detail,
			List<FieldViolation> violations) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(title);
		problem.setType(URI.create(ERROR_TYPE_BASE + code.toLowerCase(Locale.ROOT).replace('_', '-')));
		setInstance(problem);
		problem.setProperty("code", code);
		problem.setProperty("traceId", RequestContext.currentTraceId());
		if (violations != null && !violations.isEmpty()) {
			problem.setProperty("violations", violations);
		}
		return problem;
	}

	private static void setInstance(ProblemDetail problem) {
		String path = MDC.get(RequestContext.HTTP_PATH);
		if (path == null || path.isBlank()) {
			return;
		}
		try {
			problem.setInstance(URI.create(path));
		}
		catch (IllegalArgumentException ignored) {
			// A malformed path must not break error handling.
		}
	}

}
