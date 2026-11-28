package com.lumio.resume.api;

import java.time.Instant;

public final class ResumeResponses {
	private ResumeResponses() { }

	public record ResumeResponse(String id, String originalFilename, String fileExtension, String mimeType,
			long fileSize, String uploadStatus, String storageProvider, String malwareScanStatus,
			String extractionStatus, Instant createdAt, Instant updatedAt) { }
}
