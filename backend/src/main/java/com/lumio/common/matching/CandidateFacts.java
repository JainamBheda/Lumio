package com.lumio.common.matching;

import java.util.List;

/**
 * What the candidate has told Lumio or confirmed from their resume.
 * {@code listedSkills} come from the skills section; {@code appliedSkills} are
 * evidenced in experience or projects.
 */
public record CandidateFacts(Integer graduationYear, String degree, String fieldOfStudy, String experienceBand,
		String location, List<String> targetRoles, List<String> employmentTypes, List<String> workModes,
		List<String> listedSkills, List<String> appliedSkills, boolean hasExperienceEvidence) { }
