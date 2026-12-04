package com.lumio.outreach.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "outreach_drafts")
public class OutreachDraftEntity {

	@Id private UUID id;
	@Column(name = "user_id", nullable = false) private UUID userId;
	@Column(name = "job_id", nullable = false) private UUID jobId;
	@Column(name = "draft_type", nullable = false, length = 24) private String draftType;
	@Column(nullable = false, columnDefinition = "text") private String content;
	@Column(name = "ai_consent_at") private Instant aiConsentAt;
	@Column(name = "ai_model", nullable = false, length = 120) private String aiModel = "none";
	@Column(name = "prompt_version", nullable = false, length = 80) private String promptVersion;
	@Column(length = 200) private String subject;
	@Column(nullable = false, length = 12) private String generator = "TEMPLATE";
	@Column(nullable = false) private int version = 1;
	@CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
	@UpdateTimestamp @Column(name = "updated_at", nullable = false) private Instant updatedAt;

	protected OutreachDraftEntity() {
	}

	/** {@code consent} is null for a draft that shared nothing with a provider. */
	public OutreachDraftEntity(UUID id, UUID userId, UUID jobId, String draftType, String content, Instant consent,
			String model, String promptVersion) {
		this.id = id;
		this.userId = userId;
		this.jobId = jobId;
		this.draftType = draftType;
		this.content = content;
		this.aiConsentAt = consent;
		this.aiModel = model;
		this.promptVersion = promptVersion;
	}

	public void describe(String subject, String generator, int version) {
		this.subject = subject;
		this.generator = generator;
		this.version = version;
	}

	public void update(String content) { this.content = content; }
	public void subject(String subject) { this.subject = subject; }
	public UUID id() { return id; }
	public UUID userId() { return userId; }
	public UUID jobId() { return jobId; }
	public String draftType() { return draftType; }
	public String content() { return content; }
	public Instant aiConsentAt() { return aiConsentAt; }
	public String aiModel() { return aiModel; }
	public String promptVersion() { return promptVersion; }
	public String subject() { return subject; }
	public String generator() { return generator; }
	public int version() { return version; }
	public Instant createdAt() { return createdAt; }
	public Instant updatedAt() { return updatedAt; }
}
