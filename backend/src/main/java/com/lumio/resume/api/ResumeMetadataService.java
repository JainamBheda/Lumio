package com.lumio.resume.api;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.resume.api.ResumeResponses.ResumeResponse;
import com.lumio.resume.domain.ResumeUploadMode;
import com.lumio.resume.domain.ValidatedResumeFile;
import com.lumio.resume.infrastructure.ResumeEntity;
import com.lumio.resume.infrastructure.ResumeRepository;
import com.lumio.resume.infrastructure.ResumeStorageCleanupEntity;
import com.lumio.resume.infrastructure.ResumeStorageCleanupRepository;
import com.lumio.resume.infrastructure.ResumeUploadIntentEntity;
import com.lumio.resume.infrastructure.ResumeUploadIntentRepository;
import com.lumio.resume.infrastructure.ResumeExtractionRepository;
import com.lumio.resume.domain.ResumeExtractionStatus;

/** Owns transactional metadata changes and durable storage-cleanup intents. */
@Service
public class ResumeMetadataService {
	private final ResumeRepository resumes;
	private final ResumeUploadIntentRepository intents;
	private final ResumeStorageCleanupRepository cleanup;
	private final ResumeExtractionRepository extractions;
	private final Clock clock;

	public ResumeMetadataService(ResumeRepository resumes, ResumeUploadIntentRepository intents,
			ResumeStorageCleanupRepository cleanup, ResumeExtractionRepository extractions, Clock authClock) {
		this.resumes = resumes;
		this.intents = intents;
		this.cleanup = cleanup;
		this.extractions = extractions;
		this.clock = authClock;
	}

	@Transactional
	public UUID beginUpload(UUID ownerId, ResumeUploadMode mode, ValidatedResumeFile file,
			String objectKey, String provider) {
		boolean exists = resumes.existsByOwnerId(ownerId);
		if (mode == ResumeUploadMode.CREATE && exists) throw alreadyExists();
		if (mode == ResumeUploadMode.REPLACE && !exists) throw notFound();
		if (intents.findByOwnerId(ownerId).isPresent()) throw uploadInProgress();
		ResumeUploadIntentEntity intent = intents.saveAndFlush(new ResumeUploadIntentEntity(ownerId,
				objectKey, file.originalFilename(), file.extension(), file.mimeType(), file.size(), provider,
				file.malwareScanStatus().name(), mode == ResumeUploadMode.REPLACE));
		return intent.id();
	}

	@Transactional
	public ResumeResponse completeUpload(UUID ownerId, UUID intentId) {
		ResumeUploadIntentEntity intent = intents.findByIdAndOwnerId(intentId, ownerId)
				.orElseThrow(ResumeMetadataService::uploadInProgress);
		ResumeEntity current = resumes.findByOwnerIdForUpdate(ownerId).orElse(null);
		if (intent.replaceExisting() && current == null) throw notFound();
		if (!intent.replaceExisting() && current != null) throw alreadyExists();

		if (current == null) {
			current = new ResumeEntity(ownerId, intent.originalFilename(), intent.objectKey(),
					intent.fileExtension(), intent.mimeType(), intent.fileSize(), intent.storageProvider(),
					intent.malwareScanStatus());
		} else {
			queueCleanup(current.storageProvider(), current.objectKey());
			extractions.deleteByResumeId(current.id());
			current.update(intent.originalFilename(), intent.objectKey(), intent.fileExtension(),
					intent.mimeType(), intent.fileSize(), intent.storageProvider(), intent.malwareScanStatus());
		}
		ResumeEntity saved = resumes.saveAndFlush(current);
		intents.delete(intent);
		return response(saved);
	}

	@Transactional
	public void abortUpload(UUID ownerId, UUID intentId) {
		intents.findByIdAndOwnerId(intentId, ownerId).ifPresent(intent -> {
			queueCleanup(intent.storageProvider(), intent.objectKey());
			intents.delete(intent);
		});
	}

	@Transactional(readOnly = true)
	public ResumeResponse get(UUID ownerId) {
		return resumes.findByOwnerId(ownerId).map(ResumeMetadataService::response)
				.orElseThrow(ResumeMetadataService::notFound);
	}

	@Transactional(readOnly = true)
	public ResumeEntity getEntity(UUID ownerId) {
		return resumes.findByOwnerId(ownerId).orElseThrow(ResumeMetadataService::notFound);
	}

	@Transactional
	public boolean markExtractionProcessing(UUID ownerId, UUID resumeId, String objectKey) {
		return resumes.findByIdAndOwnerIdAndObjectKey(resumeId, ownerId, objectKey)
				.map(entity -> {
					if (!"PENDING".equals(entity.extractionStatus())) return false;
					entity.markExtractionProcessing(clock.instant());
					return true;
				}).orElse(false);
	}

	@Transactional
	public boolean finishExtraction(UUID ownerId, UUID resumeId, String objectKey, ResumeExtractionStatus status,
			String text, String errorCode) {
		return resumes.findByIdAndOwnerIdAndObjectKey(resumeId, ownerId, objectKey)
				.map(entity -> { entity.finishExtraction(status.name(), text, errorCode, clock.instant()); return true; })
				.orElse(false);
	}

	@Transactional
	public boolean delete(UUID ownerId) {
		ResumeEntity current = resumes.findByOwnerIdForUpdate(ownerId).orElse(null);
		if (current == null) return false;
		queueCleanup(current.storageProvider(), current.objectKey());
		resumes.delete(current);
		return true;
	}

	@Transactional
	public int stageExpiredUploads(Instant cutoff) {
		List<ResumeUploadIntentEntity> stale = intents.findTop100ByCreatedAtBeforeOrderByCreatedAtAsc(cutoff);
		for (ResumeUploadIntentEntity intent : stale) {
			queueCleanup(intent.storageProvider(), intent.objectKey());
			intents.delete(intent);
		}
		return stale.size();
	}

	@Transactional
	public void queueCleanup(String provider, String key) {
		if (!cleanup.existsByObjectKey(key)) cleanup.saveAndFlush(new ResumeStorageCleanupEntity(provider, key, clock.instant()));
	}

	private static ResumeResponse response(ResumeEntity entity) {
		return new ResumeResponse(entity.id().toString(), entity.originalFilename(), entity.fileExtension(),
				entity.mimeType(), entity.fileSize(), entity.uploadStatus(), entity.storageProvider(),
				entity.malwareScanStatus(), entity.extractionStatus(), entity.createdAt(), entity.updatedAt());
	}

	private static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND.value(), ErrorCodes.RESUME_NOT_FOUND,
				"Resume not found", "No resume is available for this account.");
	}

	private static ApiException alreadyExists() {
		return new ApiException(HttpStatus.CONFLICT.value(), ErrorCodes.RESUME_ALREADY_EXISTS,
				"Resume already exists", "Replace the current resume instead.");
	}

	private static ApiException uploadInProgress() {
		return new ApiException(HttpStatus.CONFLICT.value(), ErrorCodes.RESUME_UPLOAD_IN_PROGRESS,
				"Upload in progress", "A resume upload is already being processed. Try again shortly.");
	}
}
