package com.lumio.resume.api;

import com.lumio.resume.domain.ResumeExtractionSchema.ResumeReviewData;

/** Candidate edits contain values only; evidence and provenance stay server-owned. */
public final class ResumeExtractionRequests {
	private ResumeExtractionRequests() { }
	public record SaveReviewRequest(ResumeReviewData reviewData) { }
}
