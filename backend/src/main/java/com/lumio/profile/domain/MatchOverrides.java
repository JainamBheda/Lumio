package com.lumio.profile.domain;

import java.util.List;

/**
 * What the candidate changed in their matching profile, stored apart from the confirmed resume facts so
 * both survive a new confirmation. Null numbers and levels mean "use the value read from the resume".
 */
public record MatchOverrides(List<String> addedSkills, List<String> removedSkills, Integer experienceMonths,
		String seniority, List<String> hiddenAchievements, List<String> addedAchievements) {

	public MatchOverrides {
		addedSkills = addedSkills == null ? List.of() : List.copyOf(addedSkills);
		removedSkills = removedSkills == null ? List.of() : List.copyOf(removedSkills);
		hiddenAchievements = hiddenAchievements == null ? List.of() : List.copyOf(hiddenAchievements);
		addedAchievements = addedAchievements == null ? List.of() : List.copyOf(addedAchievements);
	}

	public static MatchOverrides none() {
		return new MatchOverrides(List.of(), List.of(), null, null, List.of(), List.of());
	}
}
