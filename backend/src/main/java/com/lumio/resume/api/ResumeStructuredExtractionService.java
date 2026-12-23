package com.lumio.resume.api;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.profile.api.CandidateProfileService;
import com.lumio.resume.domain.CvPolisher;
import com.lumio.resume.domain.DeterministicResumeParser;
import com.lumio.resume.domain.ResumeExtractionSchema;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeData;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeExtraction;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeReviewData;
import com.lumio.resume.domain.ResumeExtractionSchema.ReviewStatus;
import com.lumio.resume.infrastructure.ResumeEntity;
import com.lumio.resume.infrastructure.ResumeExtractionEntity;
import com.lumio.resume.infrastructure.ResumeExtractionRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Owns parsed resume data, private review edits, and idempotent profile confirmation. */
@Service
public class ResumeStructuredExtractionService {
	private static final Logger log = LoggerFactory.getLogger(ResumeStructuredExtractionService.class);
	private static final Pattern EMAIL = Pattern.compile("(?i)^[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}$");
	private static final Pattern WEB_URL = Pattern.compile("(?i)^https?://[^\\s]+$");
	private static final Pattern DATE = Pattern.compile("(?i)^(?:(?:19|20)\\d{2}(?:-(?:0[1-9]|1[0-2]))?|[A-Z][a-z]{2,8} (?:19|20)\\d{2}|Present)?$");
	private final AccountIdentityService identity;
	private final ResumeMetadataService metadata;
	private final ResumeExtractionRepository extractions;
	private final DeterministicResumeParser parser;
	private final CandidateProfileService profiles;
	private final ObjectMapper mapper;
	private final Clock clock;

	public ResumeStructuredExtractionService(AccountIdentityService identity, ResumeMetadataService metadata,
			ResumeExtractionRepository extractions, DeterministicResumeParser parser,
			CandidateProfileService profiles, ObjectMapper mapper, Clock authClock) {
		this.identity = identity;
		this.metadata = metadata;
		this.extractions = extractions;
		this.parser = parser;
		this.profiles = profiles;
		this.mapper = mapper;
		this.clock = authClock;
	}

	@Transactional
	public ResumeExtraction start(String authenticatedEmail) {
		UUID ownerId = identity.requireUserId(authenticatedEmail);
		return startForOwner(ownerId, metadata.getEntity(ownerId));
	}

	@Transactional
	public ResumeExtraction startForOwner(UUID ownerId, ResumeEntity resume) {
		var existing = extractions.findByResumeIdAndOwnerIdAndSourceObjectKey(resume.id(), ownerId, resume.objectKey());
		if (existing.isPresent()) {
			refreshUntouched(existing.get(), resume);
			return response(existing.get());
		}
		boolean readable = "COMPLETED".equals(resume.extractionStatus()) && resume.extractedText() != null
				&& !resume.extractedText().isBlank();
		String code = readable ? null : extractionError(resume.extractionStatus());
		String status = readable ? "COMPLETED" : "NEEDS_MANUAL_REVIEW";
		ReviewStatus reviewStatus = readable ? ReviewStatus.PENDING_REVIEW : ReviewStatus.NEEDS_MANUAL_REVIEW;
		ResumeData data;
		ResumeReviewData draft;
		try {
			data = readable ? parser.parse(resume.extractedText()) : emptyData();
			validateEvidence(data, readable ? resume.extractedText() : "");
			draft = initialReview(data);
		} catch (RuntimeException exception) {
			log.warn("Structured resume extraction failed (failure={})", exception.getClass().getSimpleName());
			data = emptyData();
			draft = initialReview(data);
			status = "FAILED";
			reviewStatus = ReviewStatus.NEEDS_MANUAL_REVIEW;
			code = "STRUCTURED_EXTRACTION_FAILED";
		}
		ResumeExtractionEntity entity = new ResumeExtractionEntity(resume.id(), ownerId, resume.objectKey(),
				ResumeExtractionSchema.VERSION, status, reviewStatus, mapper.valueToTree(data), mapper.valueToTree(draft), code);
		return response(extractions.saveAndFlush(entity));
	}

	/**
	 * A draft the candidate has never saved is only parser output, so it is brought up to date
	 * with the current parser. Saved or confirmed reviews are never changed here.
	 */
	private void refreshUntouched(ResumeExtractionEntity entity, ResumeEntity resume) {
		boolean untouched = entity.reviewStatus() == ReviewStatus.PENDING_REVIEW
				|| entity.reviewStatus() == ReviewStatus.NEEDS_MANUAL_REVIEW;
		if (!untouched || !ResumeExtractionSchema.VERSION.equals(entity.schemaVersion())
				|| !"COMPLETED".equals(resume.extractionStatus()) || resume.extractedText() == null
				|| resume.extractedText().isBlank()) return;
		ResumeData data;
		try {
			data = parser.parse(resume.extractedText());
			validateEvidence(data, resume.extractedText());
		} catch (RuntimeException exception) {
			log.warn("Structured resume extraction failed (failure={})", exception.getClass().getSimpleName());
			return;
		}
		JsonNode extracted = mapper.valueToTree(data);
		if (extracted.equals(entity.extractedData())) return;
		entity.reparse(extracted, mapper.valueToTree(initialReview(data)));
	}

	@Transactional(readOnly = true)
	public ResumeExtraction get(String authenticatedEmail) {
		UUID ownerId = identity.requireUserId(authenticatedEmail);
		ResumeEntity resume = metadata.getEntity(ownerId);
		return extractions.findByResumeIdAndOwnerIdAndSourceObjectKey(resume.id(), ownerId, resume.objectKey())
				.map(this::response).orElseThrow(ResumeStructuredExtractionService::extractionNotFound);
	}

	@Transactional
	public ResumeExtraction saveReview(String authenticatedEmail, ResumeReviewData reviewData) {
		UUID ownerId = identity.requireUserId(authenticatedEmail);
		ResumeExtractionEntity entity = currentExtraction(ownerId);
		if (entity.reviewStatus() == ReviewStatus.CONFIRMED) throw alreadyConfirmed();
		validateReview(reviewData);
		entity.updateReview(ReviewStatus.IN_REVIEW, mapper.valueToTree(reviewData));
		return response(entity);
	}

	@Transactional
	public ResumeExtraction reopen(String authenticatedEmail) {
		ResumeExtractionEntity entity = currentExtraction(identity.requireUserId(authenticatedEmail));
		entity.reopen();
		return response(entity);
	}

	@Transactional
	public ResumeExtraction confirm(String authenticatedEmail) {
		UUID ownerId = identity.requireUserId(authenticatedEmail);
		ResumeExtractionEntity entity = currentExtraction(ownerId);
		if (entity.reviewStatus() == ReviewStatus.CONFIRMED) return response(entity);
		validateReview(read(entity.reviewData(), ResumeReviewData.class));
		promote(ownerId, entity);
		return response(entity);
	}

	/**
	 * Saves a correction to details that are already confirmed and confirms them again, in one step: the candidate's
	 * facts are never left half changed.
	 */
	@Transactional
	public ResumeExtraction correct(String authenticatedEmail, ResumeReviewData reviewData) {
		UUID ownerId = identity.requireUserId(authenticatedEmail);
		ResumeExtractionEntity entity = currentExtraction(ownerId);
		if (entity.reviewStatus() != ReviewStatus.CONFIRMED) throw notConfirmed();
		validateReview(reviewData);
		entity.reopen();
		entity.updateReview(ReviewStatus.IN_REVIEW, mapper.valueToTree(reviewData));
		promote(ownerId, entity);
		return response(entity);
	}

	/** Wording fixes the candidate may accept, for the details as they are saved now. Changes nothing. */
	@Transactional(readOnly = true)
	public List<CvPolisher.Suggestion> suggestions(String authenticatedEmail) {
		ResumeExtractionEntity entity = currentExtraction(identity.requireUserId(authenticatedEmail));
		return CvPolisher.suggest(read(entity.reviewData(), ResumeReviewData.class));
	}

	private void promote(UUID ownerId, ResumeExtractionEntity entity) {
		JsonNode data = entity.reviewData();
		var facts = mapper.createObjectNode();
		facts.put("schemaVersion", entity.schemaVersion());
		facts.put("sourceResumeId", entity.resumeId().toString());
		facts.put("confirmedAt", clock.instant().toString());
		facts.set("data", data.deepCopy());
		profiles.confirmResumeFacts(ownerId, facts);
		entity.confirm(data.deepCopy(), clock.instant());
	}

	private ResumeExtractionEntity currentExtraction(UUID ownerId) {
		ResumeEntity resume = metadata.getEntity(ownerId);
		return extractions.findByResumeIdAndOwnerIdAndSourceObjectKey(resume.id(), ownerId, resume.objectKey())
				.orElseThrow(ResumeStructuredExtractionService::extractionNotFound);
	}

	private ResumeExtraction response(ResumeExtractionEntity entity) {
		if (!ResumeExtractionSchema.VERSION.equals(entity.schemaVersion())) throw unsupportedSchema();
		return new ResumeExtraction(entity.resumeId().toString(), entity.schemaVersion(), entity.extractionStatus(),
				entity.reviewStatus(), read(entity.extractedData(), ResumeData.class),
				read(entity.reviewData(), ResumeReviewData.class),
				entity.confirmedData() == null ? null : read(entity.confirmedData(), ResumeReviewData.class),
				entity.createdAt(), entity.updatedAt(), entity.confirmedAt());
	}

	private void validateEvidence(ResumeData data, String source) {
		JsonNode tree = mapper.valueToTree(data);
		for (JsonNode snippet : tree.findValues("evidenceSnippet"))
			if (snippet.isTextual() && !source.contains(snippet.asString())) throw new IllegalArgumentException("Evidence is not in source text.");
		for (JsonNode confidence : tree.findValues("confidence"))
			if (confidence.isNumber() && (!Double.isFinite(confidence.asDouble()) || confidence.asDouble() < 0 || confidence.asDouble() > 1))
				throw new IllegalArgumentException("Confidence is invalid.");
	}

	private void validateReview(ResumeReviewData data) {
		if (data == null) throw validationFailed();
		JsonNode tree = mapper.valueToTree(data);
		if (tree.toString().length() > 200_000 || size(data.education()) > 50 || size(data.experience()) > 50
				|| size(data.projects()) > 100 || size(data.skills()) > 200 || size(data.certifications()) > 100
				|| size(data.achievements()) > 100) throw validationFailed();
		validateStrings(tree);
	}

	private void validateStrings(JsonNode node) {
		validateNode(node, "");
	}
	private void validateNode(JsonNode value, String key) {
		if (value.isTextual() && value.asString().length() > 1000) throw validationFailed();
		if (value.isArray()) { value.forEach(item -> validateNode(item, key)); return; }
		if (value.isObject()) {
			value.properties().forEach(entry -> validateNode(entry.getValue(), entry.getKey()));
			return;
		}
		if (!value.isTextual() || value.asString().isBlank()) return;
		String text = value.asString().strip();
		String lower = key.toLowerCase(Locale.ROOT);
		if (lower.contains("email") && !EMAIL.matcher(text).matches()) throw validationFailed();
		if ((lower.contains("url") || lower.contains("link") || lower.contains("linkedin") || lower.contains("github") || lower.contains("portfolio"))
				&& !WEB_URL.matcher(text).matches()) throw validationFailed();
		if (lower.contains("date") && !DATE.matcher(text).matches()) throw validationFailed();
	}

	private static ResumeReviewData initialReview(ResumeData data) {
		var i = data.identity();
		var identity = new ResumeExtractionSchema.IdentityReview(value(i.fullName()), value(i.email()), value(i.phone()),
				value(i.location()), value(i.linkedIn()), value(i.gitHub()), value(i.portfolio()), values(i.otherProfessionalLinks()),
				value(i.headline()), value(i.summary()));
		var education = data.education().stream().map(e -> new ResumeExtractionSchema.EducationReview(value(e.institution()), value(e.degree()),
				value(e.specialization()), value(e.startDate()), value(e.endDate()), value(e.grade()), values(e.achievements()))).toList();
		var experience = data.experience().stream().map(e -> new ResumeExtractionSchema.ExperienceReview(value(e.company()), value(e.designation()),
				value(e.employmentType()), value(e.location()), value(e.startDate()), value(e.endDate()), values(e.responsibilities()),
				values(e.technologies()), values(e.accomplishments()))).toList();
		var projects = data.projects().stream().map(p -> new ResumeExtractionSchema.ProjectReview(value(p.name()), value(p.description()),
				value(p.role()), values(p.technologies()), value(p.gitHubUrl()), value(p.demoUrl()), values(p.contributions()))).toList();
		var certifications = data.certifications().stream().map(c -> new ResumeExtractionSchema.CertificationReview(value(c.name()),
				value(c.issuingOrganization()), value(c.issueDate()), value(c.expiryDate()), value(c.credentialId()), value(c.verificationUrl()))).toList();
		var achievements = data.achievements().stream().map(a -> new ResumeExtractionSchema.AchievementReview(value(a.title()),
				value(a.description()), value(a.organization()), value(a.date()), value(a.verificationUrl()))).toList();
		return new ResumeReviewData(identity, education, experience, projects, values(data.skills()), certifications, achievements);
	}
	private static String value(ResumeExtractionSchema.FieldValue value) { return value == null ? null : value.normalizedValue(); }
	private static List<String> values(List<ResumeExtractionSchema.FieldValue> values) {
		return values == null ? List.of() : values.stream().filter(java.util.Objects::nonNull).map(ResumeExtractionSchema.FieldValue::normalizedValue).toList();
	}
	private static int size(List<?> values) { return values == null ? 0 : values.size(); }
	private static ResumeData emptyData() {
		return new ResumeData(new ResumeExtractionSchema.Identity(null, null, null, null, null, null, null, List.of(), null, null), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
	}
	private static String extractionError(String status) { return "NEEDS_OCR".equals(status) ? "OCR_REQUIRED" : "EMPTY_OR_UNREADABLE_RESUME"; }
	private <T> T read(JsonNode node, Class<T> type) {
		try { return mapper.treeToValue(node, type); }
		catch (Exception exception) { throw new IllegalStateException("Persisted resume extraction data is invalid.", exception); }
	}
	private static ApiException extractionNotFound() {
		return new ApiException(HttpStatus.NOT_FOUND.value(), ErrorCodes.RESUME_EXTRACTION_NOT_FOUND, "Extraction not found", "No current resume extraction is available.");
	}
	private static ApiException alreadyConfirmed() {
		return new ApiException(HttpStatus.CONFLICT.value(), ErrorCodes.CONFLICT, "Review complete", "Confirmed resume facts can no longer be edited.");
	}
	private static ApiException notConfirmed() {
		return new ApiException(HttpStatus.CONFLICT.value(), ErrorCodes.CONFLICT, "Not confirmed yet", "Confirm your resume details before correcting them.");
	}
	private static ApiException validationFailed() {
		return new ApiException(HttpStatus.BAD_REQUEST.value(), ErrorCodes.VALIDATION_FAILED, "Invalid review data", "Review values contain unsupported formats or exceed allowed limits.");
	}
	private static ApiException unsupportedSchema() {
		return new ApiException(HttpStatus.CONFLICT.value(), ErrorCodes.CONFLICT, "Unsupported schema", "This extraction needs an application update before it can be reviewed.");
	}
}
