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
public final class AuthService {

	public static final String GENERIC_EMAIL_RESPONSE =
			"If the address can be used, an email has been sent.";
	public static final String GENERIC_RESET_RESPONSE =
			"If an account exists, password reset instructions have been sent.";

	private final UserAccountRepository userRepository;
	private final AuthTokenService tokenService;
	private final AuthRequestValidator validator;
	private final AuthenticationManager authenticationManager;
	private final PasswordEncoder passwordEncoder;
	private final AuthProperties properties;
	private final Clock clock;

	public AuthService(UserAccountRepository userRepository, AuthTokenService tokenService,
			AuthRequestValidator validator, AuthenticationManager authenticationManager,
			PasswordEncoder passwordEncoder, AuthProperties properties, Clock clock) {
		this.userRepository = userRepository;
		this.tokenService = tokenService;
		this.validator = validator;
		this.authenticationManager = authenticationManager;
		this.passwordEncoder = passwordEncoder;
		this.properties = properties;
		this.clock = clock;
	}

	@Transactional
	public void register(String submittedEmail, String password) {
		validator.validateEmail(submittedEmail);
		validator.validatePassword(password);
		String email = EmailAddress.normalize(submittedEmail);
		String passwordHash = passwordEncoder.encode(password);

		try {
			UserAccountEntity user = userRepository.findByEmail(email).orElse(null);
			if (user == null) {
				user = new UserAccountEntity(UUID.randomUUID(), email, passwordHash, clock.instant());
				userRepository.saveAndFlush(user);
			}
			issueVerificationIfNeeded(user);
		}
		catch (DataIntegrityViolationException exception) {
			// A concurrent registration with the same address won. Do not log the
			// address or the exception: share the same generic response.
			userRepository.findByEmail(email).ifPresent(this::issueVerificationIfNeeded);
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
	public void requestVerification(String submittedEmail) {
		validator.validateEmail(submittedEmail);
		String email = EmailAddress.normalize(submittedEmail);
		userRepository.findByEmail(email).ifPresent(this::issueVerificationIfNeeded);
	}

	@Transactional
	public void verifyEmail(String rawToken) {
		validator.validateToken(rawToken);
		UUID userId = tokenService.consume(rawToken, TokenType.EMAIL_VERIFICATION)
				.orElseThrow(() -> invalidToken());
		UserAccountEntity user = userRepository.findById(userId).orElseThrow(() -> invalidToken());
		user.setEmailVerifiedAt(clock.instant());
		userRepository.saveAndFlush(user);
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
	}

	private void issueVerificationIfNeeded(UserAccountEntity user) {
		if (user.emailVerifiedAt() == null) {
			tokenService.issue(user, TokenType.EMAIL_VERIFICATION,
					Duration.ofMinutes(properties.verificationTokenMinutes()));
		}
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
