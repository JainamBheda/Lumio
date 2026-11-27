package com.lumio.resume.infrastructure;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "lumio.resume.storage")
public record ResumeStorageProperties(String provider, Path localRoot, String s3Bucket,
		String s3Region, String s3Endpoint) {
	public ResumeStorageProperties {
		provider = provider == null ? "local" : provider.strip().toLowerCase();
		if (!provider.equals("local") && !provider.equals("s3")) {
			throw new IllegalArgumentException("Resume storage provider must be local or s3.");
		}
		if (localRoot == null || s3Region == null || s3Region.isBlank()) {
			throw new IllegalArgumentException("Resume storage settings are incomplete.");
		}
		if (provider.equals("s3") && (s3Bucket == null || s3Bucket.isBlank())) {
			throw new IllegalArgumentException("An S3 bucket is required when resume storage provider is s3.");
		}
	}
}
