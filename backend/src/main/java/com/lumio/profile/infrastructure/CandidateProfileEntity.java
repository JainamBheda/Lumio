package com.lumio.profile.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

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
}
