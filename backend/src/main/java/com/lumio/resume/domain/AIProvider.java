package com.lumio.resume.domain;

import java.time.Duration;
import java.time.Instant;

/** Optional AI boundary. No implementation is registered; deterministic extraction remains complete. */
public interface AIProvider {
	AIResponse extract(AIRequest request, Duration timeout);

	/** A provider cannot receive resume text without recorded consent and approved provider terms. */
	record AIRequest(String schemaVersion, String resumeText, Instant candidateConsentAt, ProviderApproval approval) {
		public AIRequest {
			if (schemaVersion == null || resumeText == null) throw new IllegalArgumentException("Schema and resume text are required.");
			if (candidateConsentAt == null || approval == null || !approval.dataTermsReviewed()
					|| !approval.privacyReviewed()) {
				throw new IllegalArgumentException("Explicit candidate consent and provider review are required.");
			}
		}
	}
	record ProviderApproval(boolean dataTermsReviewed, boolean privacyReviewed, String reviewReference) { }
	record AIResponse(String schemaVersion, ResumeExtractionSchema.ResumeData data) { }
}
