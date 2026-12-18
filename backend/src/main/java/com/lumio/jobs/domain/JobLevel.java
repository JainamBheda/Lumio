package com.lumio.jobs.domain;

import java.util.Locale;

/** The level a listing is pitched at, from the words of its title or, failing that, the years it asks for. */
public enum JobLevel {
	INTERN, ENTRY, JUNIOR, MID, SENIOR;

	/**
	 * {@code seniorityWord} is the level word the analyser found in the title, if any. Null when neither the
	 * title, the employment type nor the years asked say anything.
	 */
	public static JobLevel of(String seniorityWord, String employmentType, Integer minimumYears) {
		if ("INTERNSHIP".equals(employmentType)) return INTERN;
		if (seniorityWord != null) {
			switch (seniorityWord.toLowerCase(Locale.ROOT)) {
				case "intern", "internship", "trainee" -> { return INTERN; }
				case "fresher", "graduate", "entry level", "entry-level" -> { return ENTRY; }
				case "junior" -> { return JUNIOR; }
				// "Manager" alone is not a level: Associate Product Manager is an entry role.
				case "senior", "staff", "lead", "principal", "team leader", "head", "director", "chief", "vice president",
						"vp", "avp", "svp", "evp" -> { return SENIOR; }
				default -> { }
			}
		}
		if (minimumYears == null) return null;
		if (minimumYears <= 0) return ENTRY;
		if (minimumYears <= 2) return JUNIOR;
		return minimumYears <= 5 ? MID : SENIOR;
	}
}
