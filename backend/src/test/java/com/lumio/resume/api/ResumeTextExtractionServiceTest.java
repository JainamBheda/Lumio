package com.lumio.resume.api;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.util.unit.DataSize;

import com.lumio.resume.domain.ResumeDocumentExtractor;
import com.lumio.resume.domain.ResumeExtractionStatus;

class ResumeTextExtractionServiceTest {
	@Test
	void timeoutsBecomeManualReviewAndDoNotPersistText() throws Exception {
		ResumeMetadataService metadata = mock(ResumeMetadataService.class);
		ResumeDocumentExtractor extractor = mock(ResumeDocumentExtractor.class);
		ThreadPoolTaskExecutor executor = executor();
		UUID owner = UUID.randomUUID();
		UUID resume = UUID.randomUUID();
		when(metadata.markExtractionProcessing(owner, resume, "resume/key.pdf")).thenReturn(true);
		when(extractor.supports("pdf")).thenReturn(true);
		when(extractor.extract(eq(new byte[] {1}), eq(200), eq(1000))).thenAnswer(invocation -> {
			try { Thread.sleep(500); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
			return "late text";
		});
		try {
			service(metadata, extractor, executor, Duration.ofMillis(10), DataSize.ofKilobytes(1))
					.process(owner, resume, "resume/key.pdf", "pdf", new byte[] {1});
			verify(metadata).finishExtraction(eq(owner), eq(resume), eq("resume/key.pdf"),
					eq(ResumeExtractionStatus.MANUAL_REVIEW), eq((String) null), eq("EXTRACTION_TIMEOUT"));
		} finally {
			executor.shutdown();
		}
	}

	@Test
	void docxSizeLimitIsAppliedBeforeSubmittingTheExtractor() throws Exception {
		ResumeMetadataService metadata = mock(ResumeMetadataService.class);
		ResumeDocumentExtractor extractor = mock(ResumeDocumentExtractor.class);
		ThreadPoolTaskExecutor executor = executor();
		UUID owner = UUID.randomUUID();
		UUID resume = UUID.randomUUID();
		when(metadata.markExtractionProcessing(owner, resume, "resume/key.docx")).thenReturn(true);
		try {
			service(metadata, extractor, executor, Duration.ofSeconds(1), DataSize.ofBytes(1))
					.process(owner, resume, "resume/key.docx", "docx", new byte[] {1, 2});
			verify(extractor, never()).extract(any(byte[].class), eq(200), eq(1000));
			verify(metadata).finishExtraction(eq(owner), eq(resume), eq("resume/key.docx"),
					eq(ResumeExtractionStatus.MANUAL_REVIEW), eq((String) null), eq("DOCX_SIZE_LIMIT_EXCEEDED"));
		} finally {
			executor.shutdown();
		}
	}

	private static ResumeTextExtractionService service(ResumeMetadataService metadata,
			ResumeDocumentExtractor extractor, ThreadPoolTaskExecutor executor, Duration timeout, DataSize maxDocxSize) {
		ResumeProperties properties = new ResumeProperties(DataSize.ofMegabytes(10), 10, Duration.ofHours(1),
				Duration.ofMinutes(1), Duration.ofMinutes(15), 200, maxDocxSize, 1000, timeout);
		return new ResumeTextExtractionService(metadata, List.of(extractor), properties, executor);
	}

	private static ThreadPoolTaskExecutor executor() {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(1);
		executor.setMaxPoolSize(1);
		executor.setQueueCapacity(1);
		executor.initialize();
		return executor;
	}
}
