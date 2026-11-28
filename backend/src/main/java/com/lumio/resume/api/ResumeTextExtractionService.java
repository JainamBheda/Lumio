package com.lumio.resume.api;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import com.lumio.resume.domain.ResumeDocumentExtractor;
import com.lumio.resume.domain.ResumeExtractionException;
import com.lumio.resume.domain.ResumeExtractionStatus;

/** Runs bounded extraction after the private object and its metadata have committed. */
@Service
public class ResumeTextExtractionService {
	private static final Logger log = LoggerFactory.getLogger(ResumeTextExtractionService.class);
	private final ResumeMetadataService metadata;
	private final List<ResumeDocumentExtractor> extractors;
	private final ResumeProperties properties;
	private final ThreadPoolTaskExecutor executor;

	public ResumeTextExtractionService(ResumeMetadataService metadata, List<ResumeDocumentExtractor> extractors,
			ResumeProperties properties, ThreadPoolTaskExecutor resumeExtractionExecutor) {
		this.metadata = metadata;
		this.extractors = List.copyOf(extractors);
		this.properties = properties;
		this.executor = resumeExtractionExecutor;
	}

	public void process(UUID ownerId, UUID resumeId, String objectKey, String extension, byte[] bytes) {
		if (!metadata.markExtractionProcessing(ownerId, resumeId, objectKey)) return;
		ResumeExtractionStatus status;
		String text = null;
		String errorCode = null;
		try {
			if ("docx".equalsIgnoreCase(extension) && bytes.length > properties.extractionMaxDocxSize().toBytes()) {
				throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "DOCX_SIZE_LIMIT_EXCEEDED");
			}
			ResumeDocumentExtractor extractor = extractors.stream().filter(item -> item.supports(extension)).findFirst()
					.orElseThrow(() -> new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "UNSUPPORTED_DOCUMENT"));
			Future<String> extraction = null;
			try {
				extraction = executor.submit(() -> extractor.extract(bytes,
						properties.extractionMaxPdfPages(), properties.extractionMaxTextCharacters()));
				text = extraction.get(properties.extractionTimeout().toMillis(), TimeUnit.MILLISECONDS);
				status = ResumeExtractionStatus.COMPLETED;
			} catch (TimeoutException exception) {
				if (extraction != null) extraction.cancel(true);
				status = ResumeExtractionStatus.MANUAL_REVIEW;
				errorCode = "EXTRACTION_TIMEOUT";
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				status = ResumeExtractionStatus.MANUAL_REVIEW;
				errorCode = "EXTRACTION_INTERRUPTED";
			} catch (ExecutionException exception) {
				Throwable cause = exception.getCause();
				if (cause instanceof ResumeExtractionException extractionException) {
					status = extractionException.status();
					errorCode = extractionException.safeCode();
				} else {
					status = ResumeExtractionStatus.FAILED;
					errorCode = "EXTRACTION_FAILED";
					log.warn("Resume extraction failed (type={})", cause == null ? "unknown" : cause.getClass().getSimpleName());
				}
			} catch (RejectedExecutionException exception) {
				status = ResumeExtractionStatus.MANUAL_REVIEW;
				errorCode = "EXTRACTION_CAPACITY_REACHED";
			}
		} catch (ResumeExtractionException exception) {
			status = exception.status();
			errorCode = exception.safeCode();
		} catch (RuntimeException exception) {
			status = ResumeExtractionStatus.FAILED;
			errorCode = "EXTRACTION_FAILED";
			log.warn("Resume extraction failed (type={})", exception.getClass().getSimpleName());
		}
		if (!metadata.finishExtraction(ownerId, resumeId, objectKey, status, text, errorCode)) {
			log.info("Resume extraction result ignored because the active document changed");
		}
	}
}
