package com.lumio.resume.api;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.resume.api.ResumeResponses.ResumeResponse;
import com.lumio.resume.domain.ResumeFileValidator;
import com.lumio.resume.domain.ResumeUploadMode;
import com.lumio.resume.domain.ValidatedResumeFile;
import com.lumio.resume.infrastructure.ResumeEntity;
import com.lumio.resume.infrastructure.ResumeObjectStorage;
import com.lumio.resume.api.ResumeMetadataService;
import com.lumio.resume.infrastructure.ResumeStorageCleanupService;
import com.lumio.resume.infrastructure.ResumeStorageRegistry;
import com.lumio.resume.infrastructure.ResumeUploadRateLimiter;

/** Authenticated use cases for the single active resume owned by an account. */
@Service
public class ResumeManagementService {
	private static final Logger log = LoggerFactory.getLogger(ResumeManagementService.class);
	private final AccountIdentityService identity;
	private final ResumeMetadataService metadata;
	private final ResumeFileValidator validator;
	private final ResumeUploadRateLimiter rateLimiter;
	private final ResumeStorageRegistry storage;
	private final ResumeStorageCleanupService cleanup;
	private final ResumeTextExtractionService extraction;
	private final ResumeStructuredExtractionService structuredExtraction;
	private final com.lumio.common.analytics.ProductEvents events;

	public ResumeManagementService(AccountIdentityService identity, ResumeMetadataService metadata,
			ResumeFileValidator validator, ResumeUploadRateLimiter rateLimiter, ResumeStorageRegistry storage,
			ResumeStorageCleanupService cleanup, ResumeTextExtractionService extraction,
			ResumeStructuredExtractionService structuredExtraction, com.lumio.common.analytics.ProductEvents events) {
		this.events = events;
		this.identity = identity;
		this.metadata = metadata;
		this.validator = validator;
		this.rateLimiter = rateLimiter;
		this.storage = storage;
		this.cleanup = cleanup;
		this.extraction = extraction;
		this.structuredExtraction = structuredExtraction;
	}

	public ResumeResponse get(String email) {
		return metadata.get(identity.requireUserId(email));
	}

	public ResumeResponse upload(String email, MultipartFile multipart, ResumeUploadMode mode) {
		UUID ownerId = identity.requireUserId(email);
		if (!rateLimiter.tryAcquire(ownerId)) {
			throw new ApiException(HttpStatus.TOO_MANY_REQUESTS.value(), ErrorCodes.RATE_LIMITED,
					"Upload limit reached", "Too many resume uploads. Please wait before trying again.");
		}
		ValidatedResumeFile file = validator.validate(multipart);
		ResumeObjectStorage provider = storage.current();
		String objectKey = "resume/" + UUID.randomUUID() + "." + file.extension();
		UUID intentId;
		try {
			intentId = metadata.beginUpload(ownerId, mode, file, objectKey, provider.provider());
		} catch (DataIntegrityViolationException exception) {
			throw uploadInProgress();
		}

		try {
			provider.put(objectKey, file.content(), file.mimeType());
		} catch (Exception exception) {
			metadata.abortUpload(ownerId, intentId);
			cleanup.processDue();
			log.warn("Resume object upload failed (provider={}, failure={})", provider.provider(),
					exception.getClass().getSimpleName());
			throw storageUnavailable();
		}

		try {
			ResumeResponse response = metadata.completeUpload(ownerId, intentId);
			cleanup.processDue();
			extraction.process(ownerId, UUID.fromString(response.id()), objectKey, file.extension(), file.content());
			structuredExtraction.startForOwner(ownerId, metadata.getEntity(ownerId));
			ResumeResponse stored = metadata.get(ownerId);
			events.record(ownerId, "COMPLETED".equals(stored.extractionStatus())
					? com.lumio.common.analytics.ProductEvents.Name.RESUME_PARSED : com.lumio.common.analytics.ProductEvents.Name.RESUME_PARSE_FAILED);
			return stored;
		} catch (ApiException exception) {
			throw exception;
		} catch (Exception exception) {
			// The durable intent still points to the newly stored object and will be cleaned after its timeout.
			log.error("Resume metadata commit failed ({})", exception.getClass().getSimpleName());
			throw storageUnavailable();
		}
	}

	public StoredResume open(String email) {
		ResumeEntity entity = metadata.getEntity(identity.requireUserId(email));
		try {
			return new StoredResume(entity.originalFilename(), entity.mimeType(), entity.fileSize(),
					storage.forProvider(entity.storageProvider()).open(entity.objectKey()));
		} catch (IOException | RuntimeException exception) {
			log.error("Resume download failed ({})", exception.getClass().getSimpleName());
			throw storageUnavailable();
		}
	}

	public void delete(String email) {
		if (!metadata.delete(identity.requireUserId(email))) throw notFound();
		cleanup.processDue();
	}

	private static ApiException uploadInProgress() {
		return new ApiException(HttpStatus.CONFLICT.value(), ErrorCodes.RESUME_UPLOAD_IN_PROGRESS,
				"Upload in progress", "A resume upload is already being processed. Try again shortly.");
	}

	private static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND.value(), ErrorCodes.RESUME_NOT_FOUND,
				"Resume not found", "No resume is available for this account.");
	}

	private static ApiException storageUnavailable() {
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodes.RESUME_STORAGE_UNAVAILABLE,
				"Resume storage unavailable", "The resume could not be stored or retrieved. Please try again.");
	}

	public record StoredResume(String originalFilename, String mimeType, long size, InputStream stream) implements AutoCloseable {
		@Override public void close() throws IOException { stream.close(); }
	}
}
