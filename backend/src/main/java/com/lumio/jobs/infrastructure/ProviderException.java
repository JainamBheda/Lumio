package com.lumio.jobs.infrastructure;

/** A provider fetch that failed. The message is a short code that is safe to store and show. */
public class ProviderException extends RuntimeException {

	private final int rateLimitResponses;

	public ProviderException(String code, int rateLimitResponses) {
		super(code);
		this.rateLimitResponses = rateLimitResponses;
	}

	public int rateLimitResponses() {
		return rateLimitResponses;
	}
}
