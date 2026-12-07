package com.lumio.outreach.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything a styled email may say. About the candidate: only facts they confirmed from their resume and their own
 * changes. About the job: the title, the employer, the skills the listing asks for and one sentence it says about the
 * employer. Nothing else is shared with a model or accepted from one.
 *
 * @param matchedSkills the candidate's skills the listing asks for, in the listing's order
 * @param observation a sentence the listing says about the employer or team, quoted as written; may be null
 * @param recipientName the person the email is addressed to, when the address came with a name
 * @param currentYear for phrasing the graduation year as past or future
 */
public record OutreachFacts(String candidateName, String degree, String fieldOfStudy, String institution,
		Integer graduationYear, Integer experienceMonths, List<String> skills, List<String> matchedSkills, List<Win> wins,
		List<String> employers, List<String> roles, List<String> projects, String jobTitle, String company,
		String observation, String recipientName, int currentYear) {

	/**
	 * A confirmed result. {@code place} is where it happened (employer, project or awarding body), when known;
	 * {@code workplace} says it is an employer, so "At {place}, I ..." reads right.
	 */
	public record Win(String text, String place, boolean workplace, List<String> metrics) { }

	public OutreachFacts {
		skills = List.copyOf(skills);
		matchedSkills = List.copyOf(matchedSkills);
		wins = List.copyOf(wins);
		employers = List.copyOf(employers);
		roles = List.copyOf(roles);
		projects = List.copyOf(projects);
	}

	/** "2 years", "8 months", or null when unknown or under a month. */
	public String experienceText() {
		if (experienceMonths == null || experienceMonths < 1) return null;
		if (experienceMonths < 12) return experienceMonths + (experienceMonths == 1 ? " month" : " months");
		int years = experienceMonths / 12;
		return years + (years == 1 ? " year" : " years");
	}

	public String recipientFirstName() {
		return firstName(recipientName);
	}

	/** "Priya" from "Priya Shah"; null for no name, an initial or a title such as "Dr.". */
	public static String firstName(String name) {
		if (name == null || name.isBlank()) return null;
		String first = name.strip().split("\\s+")[0];
		return first.length() < 2 || first.endsWith(".") ? null : first;
	}

	/** Every fact as a line of text, for checking what a draft says against. */
	public List<String> statements() {
		List<String> lines = new ArrayList<>();
		add(lines, candidateName, degree, fieldOfStudy, institution, graduationYear == null ? null : graduationYear.toString(),
				experienceText(), jobTitle, company, observation, recipientName);
		lines.addAll(skills);
		lines.addAll(employers);
		lines.addAll(roles);
		lines.addAll(projects);
		wins.forEach(win -> {
			lines.add(win.text());
			if (win.place() != null) lines.add(win.place());
		});
		return lines;
	}

	private static void add(List<String> lines, String... values) {
		for (String value : values) {
			if (value != null && !value.isBlank()) lines.add(value);
		}
	}
}
