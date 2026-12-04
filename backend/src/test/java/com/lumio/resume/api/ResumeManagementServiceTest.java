package com.lumio.resume.api;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.resume.domain.MalwareScanStatus;
import com.lumio.resume.domain.ResumeFileValidator;
import com.lumio.resume.domain.ResumeUploadMode;
import com.lumio.resume.domain.ValidatedResumeFile;
import com.lumio.resume.infrastructure.ResumeObjectStorage;
import com.lumio.resume.infrastructure.ResumeStorageCleanupService;
import com.lumio.resume.infrastructure.ResumeStorageRegistry;
import com.lumio.resume.infrastructure.ResumeUploadRateLimiter;

class ResumeManagementServiceTest {
	private static final String EMAIL = "candidate@example.com";
	private static final String MIME = ResumeFileValidator.PDF_MIME;
	private static final byte[] CONTENT = new byte[] {'%', 'P', 'D', 'F', '-'};

	@Test
	void storageFailureAbortsOnlyTheNewUploadAndKeepsReplacementMetadataUntouched() throws Exception {
		UUID ownerId = UUID.randomUUID();
		UUID intentId = UUID.randomUUID();
		MultipartFile multipart = mock(MultipartFile.class);
		ValidatedResumeFile file = new ValidatedResumeFile(CONTENT, "new.pdf", "pdf", MIME,
				CONTENT.length, MalwareScanStatus.NOT_CONFIGURED);
		AccountIdentityService identity = mock(AccountIdentityService.class);
		ResumeMetadataService metadata = mock(ResumeMetadataService.class);
		ResumeFileValidator validator = mock(ResumeFileValidator.class);
		ResumeUploadRateLimiter rateLimiter = mock(ResumeUploadRateLimiter.class);
		ResumeStorageRegistry storage = mock(ResumeStorageRegistry.class);
		ResumeStorageCleanupService cleanup = mock(ResumeStorageCleanupService.class);
		ResumeTextExtractionService extraction = mock(ResumeTextExtractionService.class);
		ResumeStructuredExtractionService structuredExtraction = mock(ResumeStructuredExtractionService.class);
		ResumeObjectStorage provider = mock(ResumeObjectStorage.class);

		when(identity.requireUserId(EMAIL)).thenReturn(ownerId);
		when(rateLimiter.tryAcquire(ownerId)).thenReturn(true);
		when(validator.validate(multipart)).thenReturn(file);
		when(storage.current()).thenReturn(provider);
		when(provider.provider()).thenReturn("local");
		when(metadata.beginUpload(eq(ownerId), eq(ResumeUploadMode.REPLACE), eq(file), anyString(), eq("local")))
				.thenReturn(intentId);
		doThrow(new IOException("private disk failure")).when(provider).put(anyString(), eq(CONTENT), eq(MIME));

		ResumeManagementService service = new ResumeManagementService(identity, metadata, validator, rateLimiter,
				storage, cleanup, extraction, structuredExtraction,
				org.mockito.Mockito.mock(com.lumio.common.analytics.ProductEvents.class));
		assertThatThrownBy(() -> service.upload(EMAIL, multipart, ResumeUploadMode.REPLACE))
				.isInstanceOf(ApiException.class)
				.satisfies(error -> {
					ApiException apiError = (ApiException) error;
					org.assertj.core.api.Assertions.assertThat(apiError.status()).isEqualTo(503);
				});

		verify(metadata).abortUpload(ownerId, intentId);
		verify(metadata, never()).completeUpload(any(), any());
		verify(cleanup).processDue();
		verify(provider, never()).delete(anyString());
	}

	@Test
	void databaseFailureLeavesTheDurableUploadIntentForScheduledCleanup() throws Exception {
		UUID ownerId = UUID.randomUUID();
		UUID intentId = UUID.randomUUID();
		MultipartFile multipart = mock(MultipartFile.class);
		ValidatedResumeFile file = new ValidatedResumeFile(CONTENT, "new.pdf", "pdf", MIME,
				CONTENT.length, MalwareScanStatus.NOT_CONFIGURED);
		AccountIdentityService identity = mock(AccountIdentityService.class);
		ResumeMetadataService metadata = mock(ResumeMetadataService.class);
		ResumeFileValidator validator = mock(ResumeFileValidator.class);
		ResumeUploadRateLimiter rateLimiter = mock(ResumeUploadRateLimiter.class);
		ResumeStorageRegistry storage = mock(ResumeStorageRegistry.class);
		ResumeStorageCleanupService cleanup = mock(ResumeStorageCleanupService.class);
		ResumeTextExtractionService extraction = mock(ResumeTextExtractionService.class);
		ResumeStructuredExtractionService structuredExtraction = mock(ResumeStructuredExtractionService.class);
		ResumeObjectStorage provider = mock(ResumeObjectStorage.class);

		when(identity.requireUserId(EMAIL)).thenReturn(ownerId);
		when(rateLimiter.tryAcquire(ownerId)).thenReturn(true);
		when(validator.validate(multipart)).thenReturn(file);
		when(storage.current()).thenReturn(provider);
		when(provider.provider()).thenReturn("local");
		when(metadata.beginUpload(eq(ownerId), eq(ResumeUploadMode.REPLACE), eq(file), anyString(), eq("local")))
				.thenReturn(intentId);
		when(metadata.completeUpload(ownerId, intentId)).thenThrow(new IllegalStateException("database failure"));

		ResumeManagementService service = new ResumeManagementService(identity, metadata, validator, rateLimiter,
				storage, cleanup, extraction, structuredExtraction,
				org.mockito.Mockito.mock(com.lumio.common.analytics.ProductEvents.class));
		assertThatThrownBy(() -> service.upload(EMAIL, multipart, ResumeUploadMode.REPLACE))
				.isInstanceOf(ApiException.class)
				.satisfies(error -> org.assertj.core.api.Assertions.assertThat(((ApiException) error).status()).isEqualTo(503));

		verify(provider).put(anyString(), eq(CONTENT), eq(MIME));
		verify(metadata).completeUpload(ownerId, intentId);
		verify(metadata, never()).abortUpload(ownerId, intentId);
		verify(cleanup, never()).processDue();
	}
}
