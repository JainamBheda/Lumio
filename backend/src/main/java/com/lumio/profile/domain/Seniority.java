package com.lumio.profile.domain;

/**
 * A candidate's career level for matching, from months in roles other than internships. The candidate
 * can override it, because dates on a resume do not tell the whole story.
 */
public enum Seniority {
	STUDENT, ENTRY, JUNIOR, MID, SENIOR;

	/** {@code studying} is true while the candidate's graduation year is still ahead. */
	public static Seniority fromExperience(int professionalMonths, boolean studying) {
		if (professionalMonths < 12) return studying ? STUDENT : ENTRY;
		if (professionalMonths < 36) return JUNIOR;
		if (professionalMonths < 72) return MID;
		return SENIOR;
	}
}
