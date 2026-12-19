package com.lumio.auth.api;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.domain.EmailAddress;
import com.lumio.auth.domain.TokenType;
import com.lumio.auth.infrastructure.UserAccountEntity;
import com.lumio.auth.infrastructure.UserAccountRepository;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

/** Application workflows for email/password identity. */
@Service
public class AuthService {

	public static final String GENERIC_RESET_RESPONSE =
			"If an account exists, password reset instructions have been sent.";

	private final UserAccountRepository userRepository;
	private final AuthTokenService tokenService;
	private final AuthRequestValidator validator;
	private final AuthenticationManager authenticationManager;
	private final PasswordEncoder passwordEncoder;
	private final AuthProperties properties;
	private final Clock clock;
	private final AuthSessionService sessions;
	private final ExtensionKeyService extensionKeys;

	public AuthService(UserAccountRepository userRepository, AuthTokenService tokenService,
			AuthRequestValidator validator, AuthenticationManager authenticationManager,
			PasswordEncoder passwordEncoder, AuthProperties properties, Clock clock,
			AuthSessionService sessions, ExtensionKeyService extensionKeys) {
		this.sessions = sessions;
		this.extensionKeys = extensionKeys;
		this.userRepository = userRepository;
		this.tokenService = tokenService;
		this.validator = validator;
		this.authenticationManager = authenticationManager;
		this.passwordEncoder = passwordEncoder;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * Creates a password account. The address is not verified: {@code email_verified_at}
	 * stays empty until a password reset or Google sign-in proves ownership.
	 */
	@Transactional
	public void register(String submittedEmail, String password) {
		validator.validateEmail(submittedEmail);
		validator.validatePassword(password);
		String email = EmailAddress.normalize(submittedEmail);
		if (userRepository.findByEmail(email).isPresent()) {
			throw emailAlreadyRegistered();
		}
		try {
			userRepository.saveAndFlush(new UserAccountEntity(UUID.randomUUID(), email,
					passwordEncoder.encode(password), clock.instant()));
		}
		catch (DataIntegrityViolationException exception) {
			// A concurrent registration with the same address won. Do not log the
			// address or the exception.
			throw emailAlreadyRegistered();
		}
	}

	public Authentication authenticate(String submittedEmail, String password) {
		validator.validateEmail(submittedEmail);
		if (password == null || password.isBlank()) {
			validator.validatePassword(password);
		}
		String email = EmailAddress.normalize(submittedEmail);
		try {
			return authenticationManager.authenticate(
					new UsernamePasswordAuthenticationToken(email, password));
		}
		catch (AuthenticationException exception) {
			throw invalidCredentials();
		}
	}

	@Transactional
	public void requestPasswordReset(String submittedEmail) {
		validator.validateEmail(submittedEmail);
		String email = EmailAddress.normalize(submittedEmail);
		userRepository.findByEmail(email).ifPresent(user ->
				tokenService.issue(user, TokenType.PASSWORD_RESET,
						Duration.ofMinutes(properties.passwordResetTokenMinutes())));
	}

	@Transactional
	public void resetPassword(String rawToken, String newPassword) {
		validator.validateToken(rawToken);
		validator.validatePassword(newPassword);
		UUID userId = tokenService.consume(rawToken, TokenType.PASSWORD_RESET)
				.orElseThrow(() -> invalidToken());
		UserAccountEntity user = userRepository.findById(userId).orElseThrow(() -> invalidToken());
		user.setPasswordHash(passwordEncoder.encode(newPassword));
		if (user.emailVerifiedAt() == null) {
			user.setEmailVerifiedAt(clock.instant());
		}
		userRepository.saveAndFlush(user);
		tokenService.revokeAll(userId, TokenType.PASSWORD_RESET);
		extensionKeys.revoke(userId);
		sessions.revokeAll(user.email());
	}

	private static ApiException emailAlreadyRegistered() {
		return new ApiException(409, ErrorCodes.EMAIL_ALREADY_EXISTS, "Account exists",
				"An account with this email already exists.");
	}

	private static ApiException invalidCredentials() {
		return new ApiException(401, ErrorCodes.UNAUTHORIZED, "Unauthorized",
				"The email or password is incorrect.");
	}

	private static ApiException invalidToken() {
		return new ApiException(400, ErrorCodes.TOKEN_INVALID, "Invalid token",
				"The link is invalid or has expired.");
	}

}
