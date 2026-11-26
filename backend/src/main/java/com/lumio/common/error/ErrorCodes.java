package com.lumio.common.error;

/**
 * Stable machine-readable codes for API errors.
 *
 * <p>Codes are part of the client contract. Add new codes rather than changing the
 * meaning of an existing one.
 */
public final class ErrorCodes {

	public static final String VALIDATION_FAILED = "VALIDATION_FAILED";
	public static final String MALFORMED_REQUEST = "MALFORMED_REQUEST";
	public static final String TYPE_MISMATCH = "TYPE_MISMATCH";
	public static final String METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED";
	public static final String NOT_FOUND = "NOT_FOUND";
	public static final String UNAUTHORIZED = "UNAUTHORIZED";
	public static final String FORBIDDEN = "FORBIDDEN";
	public static final String CONFLICT = "CONFLICT";
	public static final String RATE_LIMITED = "RATE_LIMITED";
	public static final String TOKEN_INVALID = "TOKEN_INVALID";
	public static final String ACCOUNT_LINK_REQUIRED = "ACCOUNT_LINK_REQUIRED";
	public static final String UNEXPECTED_ERROR = "UNEXPECTED_ERROR";

	private ErrorCodes() {
	}

}
