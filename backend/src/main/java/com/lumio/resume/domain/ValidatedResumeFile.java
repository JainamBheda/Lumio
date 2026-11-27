package com.lumio.resume.domain;

public record ValidatedResumeFile(byte[] content, String originalFilename, String extension,
		String mimeType, long size, MalwareScanStatus malwareScanStatus) {
}
