package com.lumio.profile.api;

import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Validated onboarding input. Null values mean that an optional field is unanswered. */
public final class CandidateProfileRequests {
	private CandidateProfileRequests() { }

	public record SaveProfileRequest(
			@Size(max = 120) String fullName,
			@Min(1950) @Max(2100) Integer graduationYear,
			@Size(max = 120) String degree,
			@Size(max = 120) String fieldOfStudy,
			@Size(max = 160) String institution,
			@Size(max = 160) String location,
			@Size(max = 10) List<@NotNull @NotBlank @Size(max = 80) String> targetRoles,
			@Size(max = 5) List<@Pattern(regexp = "FULL_TIME|PART_TIME|CONTRACT|INTERNSHIP|TEMPORARY") String> employmentTypes,
			@Pattern(regexp = "ENTRY|EARLY_CAREER|MID_CAREER|SENIOR|CAREER_CHANGE") String experienceBand,
			@Size(max = 3) List<@Pattern(regexp = "ONSITE|HYBRID|REMOTE") String> preferredWorkModes,
			@Min(0) @Max(2) int savedStep) { }
}
