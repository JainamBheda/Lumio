package com.lumio.resume.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "resume_storage_cleanup")
public class ResumeStorageCleanupEntity {
	@Id @Column(nullable = false, updatable = false)
	private UUID id;
	@Column(name = "storage_provider", nullable = false, length = 20)
	private String storageProvider;
	@Column(name = "object_key", nullable = false, unique = true, length = 64)
	private String objectKey;
	@Column(name = "attempts", nullable = false)
	private int attempts;
	@Column(name = "next_attempt_at", nullable = false)
	private Instant nextAttemptAt;
	@CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected ResumeStorageCleanupEntity() { }

	public ResumeStorageCleanupEntity(String storageProvider, String objectKey, Instant now) {
		this.id = UUID.randomUUID();
		this.storageProvider = storageProvider;
		this.objectKey = objectKey;
		this.nextAttemptAt = now;
	}

	public void retryAt(Instant time) { this.attempts++; this.nextAttemptAt = time; }
	public UUID id() { return id; }
	public String storageProvider() { return storageProvider; }
	public String objectKey() { return objectKey; }
	public int attempts() { return attempts; }
	public Instant nextAttemptAt() { return nextAttemptAt; }
}
