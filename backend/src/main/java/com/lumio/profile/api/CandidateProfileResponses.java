package com.lumio.profile.api;

import java.util.List;

public final class CandidateProfileResponses {
	private CandidateProfileResponses() { }

	public record ProfileResponse(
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
			int savedStep,
			int completenessPercent,
			boolean complete) { }
}
