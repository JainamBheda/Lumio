package com.lumio.auth.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.domain.AuthNotificationPort;
import com.lumio.auth.domain.AuthTokenGenerator;
import com.lumio.auth.domain.AuthTokenHasher;
import com.lumio.auth.domain.TokenType;
import com.lumio.auth.infrastructure.AuthTokenEntity;
import com.lumio.auth.infrastructure.AuthTokenRepository;
import com.lumio.auth.infrastructure.UserAccountEntity;

/** Issues and consumes hashed, single-use, expiring auth tokens. */
@Service
public class AuthTokenService {

	private final AuthTokenRepository tokenRepository;
	private final AuthTokenGenerator tokenGenerator;
	private final AuthTokenHasher tokenHasher;
	private final AuthNotificationPort notifications;
	private final Clock clock;

	public AuthTokenService(AuthTokenRepository tokenRepository, AuthTokenGenerator tokenGenerator,
			AuthTokenHasher tokenHasher, AuthNotificationPort notifications, Clock clock) {
		this.tokenRepository = tokenRepository;
		this.tokenGenerator = tokenGenerator;
		this.tokenHasher = tokenHasher;
		this.notifications = notifications;
		this.clock = clock;
	}

	public void issue(UserAccountEntity user, TokenType type, Duration timeToLive) {
		String rawToken = tokenGenerator.generate();
		AuthTokenEntity token = new AuthTokenEntity(UUID.randomUUID(), user.id(), type,
				tokenHasher.hash(rawToken), clock.instant().plus(timeToLive));
		tokenRepository.save(token);
		send(user.email(), type, rawToken);
	}

	/**
	 * Atomically consumes a valid token and returns its user id. Raw tokens and
	 * hashes are never logged.
	 */
	@Transactional
	public Optional<UUID> consume(String rawToken, TokenType type) {
		String tokenHash = tokenHasher.hash(rawToken);
		Instant now = clock.instant();
		Optional<AuthTokenEntity> token = tokenRepository.findConsumable(tokenHash, type, now);
		if (token.isEmpty()) {
			return Optional.empty();
		}
		AuthTokenEntity entity = token.get();
		entity.consume(now);
		tokenRepository.saveAndFlush(entity);
		return Optional.of(entity.userId());
	}

	/** Returns the owner of a still-valid token without consuming it. */
	@Transactional
	public Optional<UUID> peek(String rawToken, TokenType type) {
		return tokenRepository.findConsumable(tokenHasher.hash(rawToken), type, clock.instant())
				.map(AuthTokenEntity::userId);
	}

	/** Retires every outstanding token of one type for a user. */
	@Transactional
	public void revokeAll(UUID userId, TokenType type) {
		tokenRepository.consumeAll(userId, type, clock.instant());
	}

	private void send(String email, TokenType type, String rawToken) {
		if (type == TokenType.EMAIL_VERIFICATION) {
			notifications.sendEmailVerification(email, rawToken);
		}
		else {
			notifications.sendPasswordReset(email, rawToken);
		}
	}

}
