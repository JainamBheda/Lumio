package com.lumio.auth.api;

import java.util.List;

import org.springframework.stereotype.Component;

import com.lumio.auth.domain.EmailAddress;
import com.lumio.auth.domain.PasswordPolicy;
import com.lumio.common.error.ApiValidationException;
import com.lumio.common.error.FieldViolation;

/** Shared server-side rules for auth request bodies. */
@Component
public final class AuthRequestValidator {

	private static final String INVALID_VALUE = "Invalid value.";

	public void validateEmail(String email) {
		if (!EmailAddress.isValid(email)) {
			throw new ApiValidationException(List.of(new FieldViolation("email", "EMAIL", INVALID_VALUE)));
		}
	}

	public void validatePassword(String password) {
		if (!PasswordPolicy.isValid(password)) {
			throw new ApiValidationException(List.of(new FieldViolation("password", "PASSWORD_POLICY",
					"Use 12 to 128 characters with at least one letter and one digit.")));
		}
	}

	public void validateToken(String token) {
		if (token == null || token.isBlank() || token.length() < 20 || token.length() > 256) {
			throw new ApiValidationException(List.of(new FieldViolation("token", "INVALID", INVALID_VALUE)));
		}
	}

}
