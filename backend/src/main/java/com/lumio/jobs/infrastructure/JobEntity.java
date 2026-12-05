package com.lumio.jobs.infrastructure;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity @Table(name="jobs")
public class JobEntity {
	@Id private UUID id;
	@Column(name="company_id", nullable=false) private UUID companyId;
	@Column(name="source_id", nullable=false) private UUID sourceId;
	@Column(name="owner_user_id") private UUID ownerUserId;
	@Column(name="external_id", nullable=false, length=240) private String externalId;
	@Column(name="normalized_title", nullable=false, length=240) private String normalizedTitle;
	@Column(name="normalized_company", nullable=false, length=220) private String normalizedCompany;
	@Column(name="normalized_location", nullable=false, length=240) private String normalizedLocation;
	@Column(name="normalized_description", nullable=false, columnDefinition="text") private String normalizedDescription;
	@Column(name="canonical_url", columnDefinition="text") private String canonicalUrl;
	@Column(name="content_fingerprint", length=64) private String contentFingerprint;
	@Column(name="deduplication_status", nullable=false, length=24) private String deduplicationStatus;
	@Column(nullable=false, length=240) private String title;
	@Column(length=240) private String location;
	@Column(name="work_mode", nullable=false, length=24) private String workMode;
	@Column(name="employment_type", nullable=false, length=32) private String employmentType;
	@Column(nullable=false, columnDefinition="text") private String description;
	@Column(name="apply_url", nullable=false, columnDefinition="text") private String applyUrl;
	@Column(name="source_url", nullable=false, columnDefinition="text") private String sourceUrl;
	@Column(name="published_at") private Instant publishedAt;
	@Column(name="first_seen_at", nullable=false) private Instant firstSeenAt;
	@Column(name="last_verified_at", nullable=false) private Instant lastVerifiedAt;
	@Column(nullable=false, length=24) private String status;
	@Column(length=300) private String compensation;
	@Column(name="expires_at") private Instant expiresAt;
	protected JobEntity() { }
	public JobEntity(UUID id, UUID companyId, UUID sourceId, String externalId, String title, String location,
			String workMode, String employmentType, String description, String applyUrl, String sourceUrl, Instant publishedAt,
			Instant now, com.lumio.jobs.domain.JobNormalizationService.NormalizedJob normalized, String deduplicationStatus) {
		this.id=id; this.companyId=companyId; this.sourceId=sourceId; this.externalId=externalId; this.title=title;
		this.location=location; this.workMode=workMode; this.employmentType=employmentType; this.description=description;
		this.applyUrl=applyUrl; this.sourceUrl=sourceUrl; this.publishedAt=publishedAt; this.firstSeenAt=now; this.lastVerifiedAt=now; this.status="ACTIVE";
		this.normalizedTitle=normalized.normalizedTitle(); this.normalizedCompany=normalized.normalizedCompany();
		this.normalizedLocation=normalized.normalizedLocation(); this.normalizedDescription=normalized.description();
		this.canonicalUrl=normalized.canonicalUrl(); this.contentFingerprint=normalized.contentFingerprint();
		this.deduplicationStatus=deduplicationStatus;
	}
	public JobEntity(UUID id, UUID companyId, UUID sourceId, UUID ownerUserId, String externalId, String title, String location,
			String workMode, String employmentType, String description, String applyUrl, String sourceUrl, Instant publishedAt,
			Instant now, com.lumio.jobs.domain.JobNormalizationService.NormalizedJob normalized, String deduplicationStatus) {
		this(id, companyId, sourceId, externalId, title, location, workMode, employmentType, description, applyUrl,
			sourceUrl, publishedAt, now, normalized, deduplicationStatus);
		this.ownerUserId=ownerUserId;
	}
	public void refresh(String title, String location, String workMode, String employmentType, String description,
			String applyUrl, String sourceUrl, Instant publishedAt, Instant now,
			com.lumio.jobs.domain.JobNormalizationService.NormalizedJob normalized) {
		this.title=title; this.location=location; this.workMode=workMode; this.employmentType=employmentType;
		this.description=description; this.applyUrl=applyUrl; this.sourceUrl=sourceUrl; this.publishedAt=publishedAt; this.lastVerifiedAt=now; this.status="ACTIVE";
		this.normalizedTitle=normalized.normalizedTitle(); this.normalizedCompany=normalized.normalizedCompany();
		this.normalizedLocation=normalized.normalizedLocation(); this.normalizedDescription=normalized.description();
		this.canonicalUrl=normalized.canonicalUrl(); this.contentFingerprint=normalized.contentFingerprint();
	}
	public void close() { status="CLOSED"; }
	public void compensation(String value) { compensation=value; }
	/** When the source says the posting closes, if it says. */
	public void expiresAt(Instant value) { expiresAt=value; }
	public Instant expiresAt() { return expiresAt; }
	public String compensation() { return compensation; }
	/** An operator confirmed this listing is distinct, so candidates may see it. */
	public void approveReview() { deduplicationStatus="CONFIRMED"; }
	public void markVerified(Instant now) { this.lastVerifiedAt=now; this.status="ACTIVE"; }
	public UUID id() { return id; } public UUID companyId() { return companyId; } public UUID sourceId() { return sourceId; }
	public UUID ownerUserId() { return ownerUserId; }
	public String externalId() { return externalId; } public String title() { return title; } public String location() { return location; }
	public String workMode() { return workMode; } public String employmentType() { return employmentType; } public String description() { return description; }
	public String applyUrl() { return applyUrl; } public String sourceUrl() { return sourceUrl; } public Instant publishedAt() { return publishedAt; }
	public Instant firstSeenAt() { return firstSeenAt; } public Instant lastVerifiedAt() { return lastVerifiedAt; } public String status() { return status; }
	public String normalizedTitle() { return normalizedTitle; } public String normalizedCompany() { return normalizedCompany; }
	public String normalizedLocation() { return normalizedLocation; } public String normalizedDescription() { return normalizedDescription; }
	public String canonicalUrl() { return canonicalUrl; } public String contentFingerprint() { return contentFingerprint; }
	public String deduplicationStatus() { return deduplicationStatus; }
}
