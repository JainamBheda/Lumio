package com.lumio.auth.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request bodies for the auth API. Values are never echoed in responses. */
public final class AuthRequests {

	private AuthRequests() {
	}

	public record CredentialsRequest(
			@NotBlank @Size(max = 254) String email,
			@NotBlank @Size(max = 128) String password) {
	}

	public record EmailRequest(@NotBlank @Size(max = 254) String email) {
	}

	public record TokenRequest(@NotBlank @Size(min = 20, max = 256) String token) {
	}

	public record VerifyEmailRequest(
			@NotBlank @Size(min = 20, max = 256) String token,
			@NotBlank @Size(max = 128) String password) {
	}

	public record PasswordResetRequest(
			@NotBlank @Size(min = 20, max = 256) String token,
			@NotBlank @Size(max = 128) String password) {
	}

	public record PasswordRequest(@NotBlank @Size(max = 128) String password) {
	}

}
