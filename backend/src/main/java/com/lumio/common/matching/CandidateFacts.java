package com.lumio.common.matching;

import java.util.List;
import java.util.Map;

/**
 * What the candidate has told Lumio or confirmed from their resume.
 * {@code listedSkills} come from the skills section; {@code appliedSkills} are
 * evidenced in experience or projects.
 *
 * <p>{@code experienceMonths} counts roles other than internships and is null when it cannot be known
 * (for example, every role on the resume is undated). {@code skillMonths} is keyed by the catalog spelling.
 * {@code seniority} is one of STUDENT, ENTRY, JUNIOR, MID or SENIOR, or null.
 */
public record CandidateFacts(Integer graduationYear, String degree, String fieldOfStudy, String experienceBand,
		String location, List<String> targetRoles, List<String> employmentTypes, List<String> workModes,
		List<String> listedSkills, List<String> appliedSkills, boolean hasExperienceEvidence,
		Integer experienceMonths, Map<String, Integer> skillMonths, String seniority, List<String> preferredLocations) {

	public CandidateFacts {
		skillMonths = skillMonths == null ? Map.of() : Map.copyOf(skillMonths);
		preferredLocations = preferredLocations == null ? List.of() : List.copyOf(preferredLocations);
	}

	/**
	 * Whether the candidate is a student or fresher: under a year of work outside internships, or a level they set
	 * themselves. Without dated roles the level is only a guess, so their own answer about experience counts first.
	 */
	public boolean fresher() {
		if (!"STUDENT".equals(seniority) && !"ENTRY".equals(seniority)) return false;
		return experienceMonths != null || experienceBand == null
				|| !List.of("EARLY_CAREER", "MID_CAREER", "SENIOR").contains(experienceBand);
	}

	/** Facts without the matching profile's derived values. */
	public CandidateFacts(Integer graduationYear, String degree, String fieldOfStudy, String experienceBand,
			String location, List<String> targetRoles, List<String> employmentTypes, List<String> workModes,
			List<String> listedSkills, List<String> appliedSkills, boolean hasExperienceEvidence) {
		this(graduationYear, degree, fieldOfStudy, experienceBand, location, targetRoles, employmentTypes, workModes,
				listedSkills, appliedSkills, hasExperienceEvidence, null, Map.of(), null, List.of());
	}
}
