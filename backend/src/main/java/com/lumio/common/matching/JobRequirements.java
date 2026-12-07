package com.lumio.common.matching;

import java.util.List;
import java.util.Set;

/** What a listing states. A null member means the listing does not say. */
public record JobRequirements(String title, String location, String workMode, String employmentType,
		Experience experience, Graduation graduation, Education education, List<Skill> skills, String description) {

	public enum Importance { REQUIRED, PREFERRED, MENTIONED }

	/** {@code maximumYears} is set when the listing gives a range, such as "2–4 years". */
	public record Experience(int minimumYears, Integer maximumYears, boolean mandatory, String evidence) {

		public Experience(int minimumYears, boolean mandatory, String evidence) {
			this(minimumYears, null, mandatory, evidence);
		}
	}

	/** Accepted graduation years; {@code fromYear} covers "2024 onwards". */
	public record Graduation(Set<Integer> years, Integer fromYear, String evidence) {
		public boolean accepts(int year) {
			return years.contains(year) || (fromYear != null && year >= fromYear);
		}
	}

	public record Education(DegreeLevel minimumLevel, Set<String> fields, boolean mandatory,
			boolean equivalentAccepted, String evidence) { }

	public record Skill(String name, Importance importance, String evidence) { }
}
