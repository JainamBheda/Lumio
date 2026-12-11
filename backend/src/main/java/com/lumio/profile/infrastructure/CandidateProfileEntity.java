package com.lumio.profile.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.json.JsonMapper;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** JPA view of the Flyway-owned candidate_profiles table. */
@Entity
@Table(name = "candidate_profiles")
public class CandidateProfileEntity {
	@Id
	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;
	@Column(name = "full_name", length = 120) private String fullName;
	@Column(name = "graduation_year") private Integer graduationYear;
	@Column(name = "degree", length = 120) private String degree;
	@Column(name = "field_of_study", length = 120) private String fieldOfStudy;
	@Column(name = "institution", length = 160) private String institution;
	@Column(name = "location", length = 160) private String location;
	@JdbcTypeCode(SqlTypes.ARRAY) @Column(name = "target_roles", columnDefinition = "text[]", nullable = false)
	private String[] targetRoles = new String[0];
	@JdbcTypeCode(SqlTypes.ARRAY) @Column(name = "employment_types", columnDefinition = "text[]", nullable = false)
	private String[] employmentTypes = new String[0];
	@Column(name = "experience_band", length = 32) private String experienceBand;
	@JdbcTypeCode(SqlTypes.ARRAY) @Column(name = "preferred_work_modes", columnDefinition = "text[]", nullable = false)
	private String[] preferredWorkModes = new String[0];
	@Column(name = "saved_step", nullable = false) private int savedStep;
	@CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
	@UpdateTimestamp @Column(name = "updated_at", nullable = false) private Instant updatedAt;
	@JdbcTypeCode(SqlTypes.JSON) @Column(name = "verified_resume_facts", nullable = false, columnDefinition = "jsonb")
	private tools.jackson.databind.JsonNode verifiedResumeFacts = new JsonMapper().createObjectNode();
	@JdbcTypeCode(SqlTypes.ARRAY) @Column(name = "preferred_locations", columnDefinition = "text[]", nullable = false)
	private String[] preferredLocations = new String[0];
	@JdbcTypeCode(SqlTypes.JSON) @Column(name = "match_overrides", nullable = false, columnDefinition = "jsonb")
	private tools.jackson.databind.JsonNode matchOverrides = new JsonMapper().createObjectNode();
	@Column(name = "checklist_dismissed_at") private Instant checklistDismissedAt;
	@Column(name = "outreach_style", length = 16) private String outreachStyle;

	protected CandidateProfileEntity() { }

	public CandidateProfileEntity(UUID userId) { this.userId = userId; }

	public void update(String fullName, Integer graduationYear, String degree, String fieldOfStudy,
			String institution, String location, String[] targetRoles, String[] employmentTypes,
			String experienceBand, String[] preferredWorkModes, int savedStep) {
		this.fullName = fullName;
		this.graduationYear = graduationYear;
		this.degree = degree;
		this.fieldOfStudy = fieldOfStudy;
		this.institution = institution;
		this.location = location;
		this.targetRoles = targetRoles;
		this.employmentTypes = employmentTypes;
		this.experienceBand = experienceBand;
		this.preferredWorkModes = preferredWorkModes;
		this.savedStep = savedStep;
	}

	public void confirmResumeFacts(tools.jackson.databind.JsonNode facts) { this.verifiedResumeFacts = facts; }

	/** The matching-profile edits; target roles and work modes are shared with onboarding. */
	public void updateMatching(String[] targetRoles, String[] preferredWorkModes, String[] preferredLocations,
			tools.jackson.databind.JsonNode matchOverrides) {
		this.targetRoles = targetRoles;
		this.preferredWorkModes = preferredWorkModes;
		this.preferredLocations = preferredLocations;
		this.matchOverrides = matchOverrides;
	}

	public UUID userId() { return userId; }
	public String fullName() { return fullName; }
	public Integer graduationYear() { return graduationYear; }
	public String degree() { return degree; }
	public String fieldOfStudy() { return fieldOfStudy; }
	public String institution() { return institution; }
	public String location() { return location; }
	public String[] targetRoles() { return targetRoles == null ? new String[0] : targetRoles.clone(); }
	public String[] employmentTypes() { return employmentTypes == null ? new String[0] : employmentTypes.clone(); }
	public String experienceBand() { return experienceBand; }
	public String[] preferredWorkModes() { return preferredWorkModes == null ? new String[0] : preferredWorkModes.clone(); }
	public int savedStep() { return savedStep; }
	public tools.jackson.databind.JsonNode verifiedResumeFacts() { return verifiedResumeFacts; }
	public String[] preferredLocations() { return preferredLocations == null ? new String[0] : preferredLocations.clone(); }
	public tools.jackson.databind.JsonNode matchOverrides() { return matchOverrides; }
	public Instant checklistDismissedAt() { return checklistDismissedAt; }
	/** Null shows the getting-started checklist again. */
	public void checklistDismissedAt(Instant value) { this.checklistDismissedAt = value; }
	public String outreachStyle() { return outreachStyle; }
	public void outreachStyle(String value) { this.outreachStyle = value; }
}
