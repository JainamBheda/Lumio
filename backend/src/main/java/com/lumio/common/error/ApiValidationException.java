package com.lumio.common.error;

import java.util.List;

/**
 * Expected validation failure with field-level details.
 *
 * <p>The message is always fixed. Only field names, stable codes, and fixed
 * explanations are exposed to clients; rejected values never are.
 */
public class ApiValidationException extends RuntimeException {

	private static final String SAFE_MESSAGE = "Request validation failed.";

	private final List<FieldViolation> violations;

	public ApiValidationException(List<FieldViolation> violations) {
		super(SAFE_MESSAGE);
		this.violations = List.copyOf(violations);
	}

	public List<FieldViolation> violations() {
		return violations;
	}

}
