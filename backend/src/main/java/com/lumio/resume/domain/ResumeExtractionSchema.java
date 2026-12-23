package com.lumio.resume.domain;

import java.time.Instant;
import java.util.List;

/** Version 1.0.0 wire and persistence schema for private resume extraction results. */
public final class ResumeExtractionSchema {
	public static final String VERSION = "1.0.0";

	private ResumeExtractionSchema() { }

	public enum ReviewStatus { PENDING_REVIEW, IN_REVIEW, CONFIRMED, NEEDS_MANUAL_REVIEW }
	public enum SourceSection { HEADER, IDENTITY, EDUCATION, EXPERIENCE, PROJECTS, SKILLS, CERTIFICATIONS, ACHIEVEMENTS, UNKNOWN }
	public enum ExtractionMethod { DETERMINISTIC, AI, MANUAL }
	public enum ValidationStatus { VALID, NEEDS_REVIEW, INVALID, MISSING }

	public record ResumeExtraction(String resumeId, String schemaVersion, String extractionStatus, ReviewStatus reviewStatus,
			ResumeData extractedData, ResumeReviewData reviewData, ResumeReviewData confirmedData,
			Instant createdAt, Instant updatedAt, Instant confirmedAt) { }

	public record ResumeData(Identity identity, List<Education> education, List<Experience> experience,
			List<Project> projects, List<FieldValue> skills, List<Certification> certifications,
			List<Achievement> achievements) { }

	public record FieldValue(String extractedValue, String normalizedValue, String candidateConfirmedValue,
			String originalText, SourceSection sourceSection, String evidenceSnippet,
			ExtractionMethod extractionMethod, double confidence, ValidationStatus validationStatus) { }

	public record Identity(FieldValue fullName, FieldValue email, FieldValue phone, FieldValue location,
			FieldValue linkedIn, FieldValue gitHub, FieldValue portfolio, List<FieldValue> otherProfessionalLinks,
			FieldValue headline, FieldValue summary) { }
	public record Education(FieldValue institution, FieldValue degree, FieldValue specialization,
			FieldValue startDate, FieldValue endDate, FieldValue grade, List<FieldValue> achievements) { }
	public record Experience(FieldValue company, FieldValue designation, FieldValue employmentType,
			FieldValue location, FieldValue startDate, FieldValue endDate, List<FieldValue> responsibilities,
			List<FieldValue> technologies, List<FieldValue> accomplishments) { }
	public record Project(FieldValue name, FieldValue description, FieldValue role, List<FieldValue> technologies,
			FieldValue gitHubUrl, FieldValue demoUrl, List<FieldValue> contributions) { }
	public record Certification(FieldValue name, FieldValue issuingOrganization, FieldValue issueDate,
			FieldValue expiryDate, FieldValue credentialId, FieldValue verificationUrl) { }
	public record Achievement(FieldValue title, FieldValue description, FieldValue organization,
			FieldValue date, FieldValue verificationUrl) { }

	/** Candidate-editable values are separate from immutable parser evidence. */
	public record ResumeReviewData(IdentityReview identity, List<EducationReview> education,
			List<ExperienceReview> experience, List<ProjectReview> projects, List<String> skills,
			List<CertificationReview> certifications, List<AchievementReview> achievements) { }
	/** {@code headline} and {@code summary} are null in reviews saved before they were read. */
	public record IdentityReview(String fullName, String email, String phone, String location,
			String linkedIn, String gitHub, String portfolio, List<String> otherProfessionalLinks, String headline, String summary) { }
	public record EducationReview(String institution, String degree, String specialization, String startDate,
			String endDate, String grade, List<String> achievements) { }
	public record ExperienceReview(String company, String designation, String employmentType, String location,
			String startDate, String endDate, List<String> responsibilities, List<String> technologies,
			List<String> accomplishments) { }
	public record ProjectReview(String name, String description, String role, List<String> technologies,
			String gitHubUrl, String demoUrl, List<String> contributions) { }
	public record CertificationReview(String name, String issuingOrganization, String issueDate, String expiryDate,
			String credentialId, String verificationUrl) { }
	public record AchievementReview(String title, String description, String organization, String date,
			String verificationUrl) { }
}
