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
 * @param places the candidate's jobs and projects with the confirmed skills used in each and what they wrote about them
 * @param duties lines the listing gives as the work, quoted as written; the first fits the candidate best
 * @param wanted whether the title is one the candidate said they are looking for
 */
public record OutreachFacts(String candidateName, String degree, String fieldOfStudy, String institution,
		Integer graduationYear, Integer experienceMonths, List<String> skills, List<String> matchedSkills, List<Win> wins,
		List<String> employers, List<String> roles, List<String> projects, String jobTitle, String company,
		String observation, String recipientName, int currentYear, List<Place> places, List<String> duties, boolean wanted) {

	/**
	 * A confirmed result. {@code place} is where it happened (employer, project or awarding body), when known;
	 * {@code workplace} says it is an employer, so "At {place}, I ..." reads right.
	 */
	public record Win(String text, String place, boolean workplace, List<String> metrics) { }

	/** A job ({@code workplace}, with the role held) or a project. {@code lines} are the candidate's own words. */
	public record Place(String name, boolean workplace, String role, List<String> skills, List<String> lines) {
		public Place {
			skills = List.copyOf(skills);
			lines = List.copyOf(lines);
		}
	}

	/** Without details of the candidate's jobs and projects or of the work the listing describes. */
	public OutreachFacts(String candidateName, String degree, String fieldOfStudy, String institution, Integer graduationYear,
			Integer experienceMonths, List<String> skills, List<String> matchedSkills, List<Win> wins, List<String> employers,
			List<String> roles, List<String> projects, String jobTitle, String company, String observation,
			String recipientName, int currentYear) {
		this(candidateName, degree, fieldOfStudy, institution, graduationYear, experienceMonths, skills, matchedSkills, wins,
				employers, roles, projects, jobTitle, company, observation, recipientName, currentYear, List.of(), List.of(), false);
	}

	public OutreachFacts {
		skills = List.copyOf(skills);
		matchedSkills = List.copyOf(matchedSkills);
		wins = List.copyOf(wins);
		employers = List.copyOf(employers);
		roles = List.copyOf(roles);
		projects = List.copyOf(projects);
		places = List.copyOf(places);
		duties = List.copyOf(duties);
	}

	/** Everything the candidate wrote about what they did: their results, then the lines about each job and project. */
	public List<String> done() {
		List<String> lines = new ArrayList<>(wins.stream().map(Win::text).toList());
		places.forEach(place -> lines.addAll(place.lines()));
		return lines;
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

	/**
	 * Every fact as a line of text, for checking what a draft says against. The listing's duties are left out: they name
	 * skills the candidate may not have.
	 */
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
		places.forEach(place -> {
			add(lines, place.name(), place.role());
			lines.addAll(place.skills());
			lines.addAll(place.lines());
		});
		return lines;
	}

	private static void add(List<String> lines, String... values) {
		for (String value : values) {
			if (value != null && !value.isBlank()) lines.add(value);
		}
	}
}
