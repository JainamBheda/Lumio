package com.lumio.profile.domain;

import java.util.List;

/** User submitted candidate profile and job search preferences. */
public record CandidateProfile(
		String fullName,
		Integer graduationYear,
		String degree,
		String fieldOfStudy,
		String institution,
		String location,
		List<String> targetRoles,
		List<String> employmentTypes,
		String experienceBand,
		List<String> preferredWorkModes,
		int savedStep) {

	public int completenessPercent() {
		int complete = 0;
		if (hasText(fullName)) complete++;
		if (graduationYear != null) complete++;
		if (hasText(degree)) complete++;
		if (hasText(fieldOfStudy)) complete++;
		if (targetRoles != null && !targetRoles.isEmpty()) complete++;
		if (employmentTypes != null && !employmentTypes.isEmpty()) complete++;
		if (hasText(experienceBand)) complete++;
		if (preferredWorkModes != null && !preferredWorkModes.isEmpty()) complete++;
		return complete * 100 / 8;
	}

	public boolean complete() {
		return completenessPercent() == 100;
	}

	private static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}
}
