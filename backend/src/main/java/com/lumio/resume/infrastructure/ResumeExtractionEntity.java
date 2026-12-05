package com.lumio.resume.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import com.lumio.resume.domain.ResumeExtractionSchema.ReviewStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Candidate-review draft for a single active resume source; never contains the raw resume text. */
@Entity
@Table(name = "resume_extractions")
public class ResumeExtractionEntity {
	@Id @Column(nullable = false, updatable = false) private UUID id;
	@Column(name = "resume_id", nullable = false, updatable = false) private UUID resumeId;
	@Column(name = "owner_id", nullable = false, updatable = false) private UUID ownerId;
	@Column(name = "source_object_key", nullable = false, updatable = false, length = 64) private String sourceObjectKey;
	@Column(name = "schema_version", nullable = false, length = 16) private String schemaVersion;
	@Column(name = "extraction_status", nullable = false, length = 24) private String extractionStatus;
	@Column(name = "review_status", nullable = false, length = 24) private String reviewStatus;
	@JdbcTypeCode(SqlTypes.JSON) @Column(name = "extracted_data", nullable = false, columnDefinition = "jsonb")
	private tools.jackson.databind.JsonNode extractedData;
	@JdbcTypeCode(SqlTypes.JSON) @Column(name = "review_data", nullable = false, columnDefinition = "jsonb")
	private tools.jackson.databind.JsonNode reviewData;
	@JdbcTypeCode(SqlTypes.JSON) @Column(name = "confirmed_data", columnDefinition = "jsonb")
	private tools.jackson.databind.JsonNode confirmedData;
	@Column(name = "error_code", length = 40) private String errorCode;
	@Column(name = "confirmed_at") private Instant confirmedAt;
	@CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
	@UpdateTimestamp @Column(name = "updated_at", nullable = false) private Instant updatedAt;

	protected ResumeExtractionEntity() { }

	public ResumeExtractionEntity(UUID resumeId, UUID ownerId, String sourceObjectKey, String schemaVersion,
			String extractionStatus, ReviewStatus reviewStatus, tools.jackson.databind.JsonNode extractedData,
			tools.jackson.databind.JsonNode reviewData, String errorCode) {
		this.id = UUID.randomUUID();
		this.resumeId = resumeId;
		this.ownerId = ownerId;
		this.sourceObjectKey = sourceObjectKey;
		this.schemaVersion = schemaVersion;
		this.extractionStatus = extractionStatus;
		this.reviewStatus = reviewStatus.name();
		this.extractedData = extractedData;
		this.reviewData = reviewData;
		this.errorCode = errorCode;
	}

	public void updateReview(ReviewStatus status, tools.jackson.databind.JsonNode reviewData) {
		if (ReviewStatus.CONFIRMED.name().equals(reviewStatus)) return;
		this.reviewStatus = status.name();
		this.reviewData = reviewData;
	}
	/** Replaces parser output that the candidate has not saved or confirmed. */
	public void reparse(tools.jackson.databind.JsonNode extractedData, tools.jackson.databind.JsonNode reviewData) {
		if (ReviewStatus.CONFIRMED.name().equals(reviewStatus) || ReviewStatus.IN_REVIEW.name().equals(reviewStatus)) return;
		this.extractedData = extractedData;
		this.reviewData = reviewData;
		this.extractionStatus = "COMPLETED";
		this.reviewStatus = ReviewStatus.PENDING_REVIEW.name();
		this.errorCode = null;
	}
	/** Lets the candidate correct a confirmed review. Verified facts stay until it is confirmed again. */
	public void reopen() {
		if (!ReviewStatus.CONFIRMED.name().equals(reviewStatus)) return;
		this.reviewStatus = ReviewStatus.IN_REVIEW.name();
		this.confirmedAt = null;
	}

	public void confirm(tools.jackson.databind.JsonNode confirmedData, Instant now) {
		if (ReviewStatus.CONFIRMED.name().equals(reviewStatus)) return;
		this.confirmedData = confirmedData;
		this.reviewStatus = ReviewStatus.CONFIRMED.name();
		this.confirmedAt = now;
	}

	public UUID id() { return id; }
	public UUID resumeId() { return resumeId; }
	public UUID ownerId() { return ownerId; }
	public String sourceObjectKey() { return sourceObjectKey; }
	public String schemaVersion() { return schemaVersion; }
	public String extractionStatus() { return extractionStatus; }
	public ReviewStatus reviewStatus() { return ReviewStatus.valueOf(reviewStatus); }
	public tools.jackson.databind.JsonNode extractedData() { return extractedData; }
	public tools.jackson.databind.JsonNode reviewData() { return reviewData; }
	public tools.jackson.databind.JsonNode confirmedData() { return confirmedData; }
	public String errorCode() { return errorCode; }
	public Instant confirmedAt() { return confirmedAt; }
	public Instant createdAt() { return createdAt; }
	public Instant updatedAt() { return updatedAt; }
}
