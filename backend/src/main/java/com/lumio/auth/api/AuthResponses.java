package com.lumio.auth.api;

/** Fixed, client-safe responses for auth workflows. */
public final class AuthResponses {

	private AuthResponses() {
	}

	public record MessageResponse(String message) {
	}

	public record SessionResponse(String status) {
	}

	public record SessionDetails(boolean authenticated, String email, boolean admin) {
	}

	public record CsrfResponse(String token) {
	}

}
