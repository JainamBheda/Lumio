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
	public static final String RESOURCE_NOT_FOUND = NOT_FOUND;
	public static final String UNAUTHORIZED = "UNAUTHORIZED";
	public static final String FORBIDDEN = "FORBIDDEN";
	public static final String CONFLICT = "CONFLICT";
	public static final String RATE_LIMITED = "RATE_LIMITED";
	public static final String FILE_TOO_LARGE = "FILE_TOO_LARGE";
	public static final String INVALID_RESUME_FILE = "INVALID_RESUME_FILE";
	public static final String RESUME_NOT_FOUND = "RESUME_NOT_FOUND";
	public static final String RESUME_ALREADY_EXISTS = "RESUME_ALREADY_EXISTS";
	public static final String RESUME_UPLOAD_IN_PROGRESS = "RESUME_UPLOAD_IN_PROGRESS";
	public static final String RESUME_STORAGE_UNAVAILABLE = "RESUME_STORAGE_UNAVAILABLE";
	public static final String RESUME_EXTRACTION_NOT_FOUND = "RESUME_EXTRACTION_NOT_FOUND";
	public static final String TOKEN_INVALID = "TOKEN_INVALID";
	public static final String ACCOUNT_LINK_REQUIRED = "ACCOUNT_LINK_REQUIRED";
	public static final String EMAIL_ALREADY_EXISTS = "EMAIL_ALREADY_EXISTS";
	public static final String PASSWORD_MISMATCH = "PASSWORD_MISMATCH";
	public static final String INSUFFICIENT_CREDITS = "INSUFFICIENT_CREDITS";
	/** Sending from Gmail is switched off for this deployment. */
	public static final String GMAIL_UNAVAILABLE = "GMAIL_UNAVAILABLE";
	/** The candidate has no working Gmail connection (never connected, disconnected, or Google asked to sign in again). */
	public static final String GMAIL_NOT_CONNECTED = "GMAIL_NOT_CONNECTED";
	public static final String UNEXPECTED_ERROR = "UNEXPECTED_ERROR";

	private ErrorCodes() {
	}

}
