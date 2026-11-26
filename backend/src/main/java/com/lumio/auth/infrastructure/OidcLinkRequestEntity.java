package com.lumio.auth.infrastructure;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** JPA view of a short-lived, single-use explicit linking request. */
@Entity
@Table(name = "oidc_link_requests")
public class OidcLinkRequestEntity {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;

	@Column(name = "provider", nullable = false, updatable = false)
	private String provider;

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

	protected OidcLinkRequestEntity() {
	}

	public OidcLinkRequestEntity(UUID id, UUID userId, String provider, String tokenHash, Instant expiresAt) {
		this.id = id;
		this.userId = userId;
		this.provider = provider;
		this.tokenHash = tokenHash;
		this.expiresAt = expiresAt;
	}

	public UUID id() {
		return id;
	}

	public UUID userId() {
		return userId;
	}

	public String provider() {
		return provider;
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
