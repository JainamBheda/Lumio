package com.lumio.auth.infrastructure;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** JPA view of the Flyway-owned external identity table. */
@Entity
@Table(name = "external_identities")
public class ExternalIdentityEntity {

	@Id
	@Column(name = "id", nullable = false, updatable = false)
	private UUID id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;

	@Column(name = "provider", nullable = false, updatable = false)
	private String provider;

	@Column(name = "subject", nullable = false, updatable = false)
	private String subject;

	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
	private Instant updatedAt;

	protected ExternalIdentityEntity() {
	}

	public ExternalIdentityEntity(UUID id, UUID userId, String provider, String subject) {
		this.id = id;
		this.userId = userId;
		this.provider = provider;
		this.subject = subject;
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

	public String subject() {
		return subject;
	}

	public Instant createdAt() {
		return createdAt;
	}

	public Instant updatedAt() {
		return updatedAt;
	}

}
