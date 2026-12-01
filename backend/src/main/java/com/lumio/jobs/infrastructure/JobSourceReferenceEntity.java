package com.lumio.jobs.infrastructure;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Keeps one provider identity and its provenance attached to a canonical job. */
@Entity
@Table(name = "job_source_references")
public class JobSourceReferenceEntity {
	@Id private UUID id;
	@Column(name = "job_id", nullable = false) private UUID jobId;
	@Column(name = "source_id", nullable = false) private UUID sourceId;
	@Column(name = "external_id", nullable = false, length = 240) private String externalId;
	@Column(name = "original_url", nullable = false, columnDefinition = "text") private String originalUrl;
	@Column(name = "canonical_url", columnDefinition = "text") private String canonicalUrl;
	@Column(name = "published_at") private Instant publishedAt;
	@Column(name = "first_seen_at", nullable = false) private Instant firstSeenAt;
	@Column(name = "last_verified_at", nullable = false) private Instant lastVerifiedAt;
	@Column(nullable = false, length = 16) private String status;

	protected JobSourceReferenceEntity() { }
	public JobSourceReferenceEntity(UUID id, UUID jobId, UUID sourceId, String externalId, String originalUrl,
		String canonicalUrl, Instant publishedAt, Instant now) {
		this.id = id; this.jobId = jobId; this.sourceId = sourceId; this.externalId = externalId;
		this.originalUrl = originalUrl; this.canonicalUrl = canonicalUrl; this.publishedAt = publishedAt;
		this.firstSeenAt = now; this.lastVerifiedAt = now; this.status = "ACTIVE";
	}
	public void refresh(String canonicalUrl, Instant publishedAt, Instant now) {
		this.canonicalUrl = canonicalUrl; this.publishedAt = publishedAt; this.lastVerifiedAt = now; this.status = "ACTIVE";
	}
	public void close() { this.status = "CLOSED"; }
	public UUID id() { return id; }
	public UUID jobId() { return jobId; }
	public UUID sourceId() { return sourceId; }
	public String externalId() { return externalId; }
	public String originalUrl() { return originalUrl; }
	public String canonicalUrl() { return canonicalUrl; }
	public Instant publishedAt() { return publishedAt; }
	public Instant firstSeenAt() { return firstSeenAt; }
	public Instant lastVerifiedAt() { return lastVerifiedAt; }
	public String status() { return status; }
}
