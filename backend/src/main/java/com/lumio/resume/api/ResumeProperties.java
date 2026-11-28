package com.lumio.resume.api;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

@ConfigurationProperties(prefix = "lumio.resume")
public record ResumeProperties(DataSize maxFileSize, int uploadLimit, Duration uploadWindow,
		Duration cleanupDelay, Duration pendingTimeout, int extractionMaxPdfPages,
		DataSize extractionMaxDocxSize, int extractionMaxTextCharacters, Duration extractionTimeout) {

	public ResumeProperties {
		if (maxFileSize == null || maxFileSize.toBytes() <= 0 || maxFileSize.toBytes() > 100L * 1024 * 1024
				|| uploadLimit <= 0
				|| uploadWindow == null || uploadWindow.isNegative() || uploadWindow.isZero()
				|| cleanupDelay == null || cleanupDelay.isNegative() || cleanupDelay.isZero()
				|| pendingTimeout == null || pendingTimeout.isNegative() || pendingTimeout.isZero()
				|| extractionMaxPdfPages <= 0 || extractionMaxPdfPages > 2_000
				|| extractionMaxDocxSize == null || extractionMaxDocxSize.toBytes() <= 0
				|| extractionMaxDocxSize.compareTo(maxFileSize) > 0
				|| extractionMaxTextCharacters <= 0 || extractionMaxTextCharacters > 10_000_000
				|| extractionTimeout == null || extractionTimeout.isNegative() || extractionTimeout.isZero()
				|| extractionTimeout.compareTo(Duration.ofMinutes(5)) > 0) {
			throw new IllegalArgumentException("Resume upload settings must be positive.");
		}
	}
}
