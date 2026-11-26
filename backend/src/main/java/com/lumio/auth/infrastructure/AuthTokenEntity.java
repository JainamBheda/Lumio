package com.lumio.auth.infrastructure;

import java.time.Instant;
import java.util.UUID;

import com.lumio.auth.domain.TokenType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** JPA view of the Flyway-owned single-use token table. */
@Entity
@Table(name = "auth_tokens")
public class AuthTokenEntity {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;

	@Enumerated(EnumType.STRING)
	@Column(name = "type", nullable = false, updatable = false)
	private TokenType type;

	@Column(name = "token_hash", nullable = false, updatable = false, unique = true)
	private String tokenHash;

	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;

	@Column(name = "consumed_at")
	private Instant consumedAt;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
	private Instant updatedAt;

	protected AuthTokenEntity() {
	}

	public AuthTokenEntity(UUID id, UUID userId, TokenType type, String tokenHash, Instant expiresAt) {
		this.id = id;
		this.userId = userId;
		this.type = type;
		this.tokenHash = tokenHash;
		this.expiresAt = expiresAt;
	}

	public UUID id() {
		return id;
	}

	public UUID userId() {
		return userId;
	}

	public TokenType type() {
		return type;
	}

	public String tokenHash() {
		return tokenHash;
	}

	public Instant expiresAt() {
		return expiresAt;
	}

	public Instant consumedAt() {
		return consumedAt;
	}

	public void consume(Instant at) {
		this.consumedAt = at;
	}

}
