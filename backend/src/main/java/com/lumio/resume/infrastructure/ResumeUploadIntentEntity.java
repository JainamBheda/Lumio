package com.lumio.resume.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Durable staging record lets a scheduled cleanup compensate interrupted uploads. */
@Entity
@Table(name = "resume_upload_intents")
public class ResumeUploadIntentEntity {
	@Id @Column(nullable = false, updatable = false)
	private UUID id;
	@Column(name = "user_id", nullable = false, unique = true, updatable = false)
	private UUID ownerId;
	@Column(name = "object_key", nullable = false, unique = true, length = 64)
	private String objectKey;
	@Column(name = "original_filename", nullable = false, length = 180)
	private String originalFilename;
	@Column(name = "file_extension", nullable = false, length = 5)
	private String fileExtension;
	@Column(name = "mime_type", nullable = false, length = 120)
	private String mimeType;
	@Column(name = "file_size", nullable = false)
	private long fileSize;
	@Column(name = "storage_provider", nullable = false, length = 20)
	private String storageProvider;
	@Column(name = "malware_scan_status", nullable = false, length = 24)
	private String malwareScanStatus;
	@Column(name = "replace_existing", nullable = false)
	private boolean replaceExisting;
	@CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected ResumeUploadIntentEntity() { }

	public ResumeUploadIntentEntity(UUID ownerId, String objectKey, String originalFilename, String fileExtension,
			String mimeType, long fileSize, String storageProvider, String malwareScanStatus, boolean replaceExisting) {
		this.id = UUID.randomUUID();
		this.ownerId = ownerId;
		this.objectKey = objectKey;
		this.originalFilename = originalFilename;
		this.fileExtension = fileExtension;
		this.mimeType = mimeType;
		this.fileSize = fileSize;
		this.storageProvider = storageProvider;
		this.malwareScanStatus = malwareScanStatus;
		this.replaceExisting = replaceExisting;
	}

	public UUID id() { return id; }
	public UUID ownerId() { return ownerId; }
	public String objectKey() { return objectKey; }
	public String originalFilename() { return originalFilename; }
	public String fileExtension() { return fileExtension; }
	public String mimeType() { return mimeType; }
	public long fileSize() { return fileSize; }
	public String storageProvider() { return storageProvider; }
	public String malwareScanStatus() { return malwareScanStatus; }
	public boolean replaceExisting() { return replaceExisting; }
	public Instant createdAt() { return createdAt; }
}
