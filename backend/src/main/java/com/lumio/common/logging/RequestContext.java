package com.lumio.common.logging;

import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.MDC;

/**
 * MDC keys and helpers for per-request correlation.
 */
public final class RequestContext {

	public static final String TRACE_ID = "traceId";
	public static final String HTTP_METHOD = "http.method";
	public static final String HTTP_PATH = "http.path";
	public static final String TRACE_HEADER = "X-Request-Id";

	private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
	private static final int MAX_VALUE_LENGTH = 256;

	private RequestContext() {
	}

	/** Generates a new opaque trace id. */
	public static String newTraceId() {
		return UUID.randomUUID().toString();
	}

	/**
	 * Accepts an inbound trace id only when it is short and free of control characters.
	 *
	 * @param candidate header value, may be {@code null}
	 * @return the safe value, or a newly generated id
	 */
	public static String sanitizeTraceId(String candidate) {
		if (candidate != null && SAFE_TRACE_ID.matcher(candidate).matches()) {
			return candidate;
		}
		return newTraceId();
	}

	/**
	 * Returns the trace id for the current request, generating one outside a request.
	 *
	 * @return non-null trace id safe for logs and API responses
	 */
	public static String currentTraceId() {
		String traceId = MDC.get(TRACE_ID);
		return traceId == null || traceId.isBlank() ? newTraceId() : traceId;
	}

	/**
	 * Redacts and bounds a value before placing it in MDC.
	 *
	 * @param value raw value, may be {@code null}
	 * @return sanitized value, or an empty string
	 */
	public static String sanitizeValue(String value) {
		if (value == null || value.isEmpty()) {
			return "";
		}
		String redacted = PiiRedactor.redact(value);
		return redacted.length() <= MAX_VALUE_LENGTH ? redacted : redacted.substring(0, MAX_VALUE_LENGTH);
	}

}
