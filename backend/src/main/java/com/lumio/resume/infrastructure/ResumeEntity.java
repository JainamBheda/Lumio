package com.lumio.resume.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Flyway-owned metadata for one active resume per user. */
@Entity
@Table(name = "resumes")
public class ResumeEntity {
	@Id
	@Column(nullable = false, updatable = false)
	private UUID id;
	@Column(name = "user_id", nullable = false, unique = true, updatable = false)
	private UUID ownerId;
	@Column(name = "original_filename", nullable = false, length = 180)
	private String originalFilename;
	@Column(name = "object_key", nullable = false, unique = true, length = 64)
	private String objectKey;
	@Column(name = "file_extension", nullable = false, length = 5)
	private String fileExtension;
	@Column(name = "mime_type", nullable = false, length = 120)
	private String mimeType;
	@Column(name = "file_size", nullable = false)
	private long fileSize;
	@Column(name = "upload_status", nullable = false, length = 20)
	private String uploadStatus;
	@Column(name = "storage_provider", nullable = false, length = 20)
	private String storageProvider;
	@Column(name = "malware_scan_status", nullable = false, length = 24)
	private String malwareScanStatus;
	@CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;
	@UpdateTimestamp @Column(name = "updated_at", nullable = false)
	private Instant updatedAt;
	@Version @Column(name = "version", nullable = false)
	private long version;

	protected ResumeEntity() { }

	public ResumeEntity(UUID ownerId, String originalFilename, String objectKey, String fileExtension,
			String mimeType, long fileSize, String storageProvider, String malwareScanStatus) {
		this.id = UUID.randomUUID();
		this.ownerId = ownerId;
		update(originalFilename, objectKey, fileExtension, mimeType, fileSize, storageProvider, malwareScanStatus);
	}

	public void update(String originalFilename, String objectKey, String fileExtension,
			String mimeType, long fileSize, String storageProvider, String malwareScanStatus) {
		this.originalFilename = originalFilename;
		this.objectKey = objectKey;
		this.fileExtension = fileExtension;
		this.mimeType = mimeType;
		this.fileSize = fileSize;
		this.uploadStatus = "AVAILABLE";
		this.storageProvider = storageProvider;
		this.malwareScanStatus = malwareScanStatus;
	}

	public UUID id() { return id; }
	public UUID ownerId() { return ownerId; }
	public String originalFilename() { return originalFilename; }
	public String objectKey() { return objectKey; }
	public String fileExtension() { return fileExtension; }
	public String mimeType() { return mimeType; }
	public long fileSize() { return fileSize; }
	public String uploadStatus() { return uploadStatus; }
	public String storageProvider() { return storageProvider; }
	public String malwareScanStatus() { return malwareScanStatus; }
	public Instant createdAt() { return createdAt; }
	public Instant updatedAt() { return updatedAt; }
}
