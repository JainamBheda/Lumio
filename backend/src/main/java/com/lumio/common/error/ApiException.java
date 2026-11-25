package com.lumio.common.error;

/**
 * Framework-neutral exception for expected API failures raised by a module.
 *
 * <p>The detail must be a fixed, client-safe sentence. Do not place exception
 * messages, rejected values, or private data in it. The shared web advice converts
 * this exception into the standard problem response.
 */
public class ApiException extends RuntimeException {

	private final int status;
	private final String code;
	private final String title;

	public ApiException(int status, String code, String title, String detail) {
		super(detail);
		this.status = status;
		this.code = code;
		this.title = title;
	}

	public int status() {
		return status;
	}

	public String code() {
		return code;
	}

	public String title() {
		return title;
	}

}
