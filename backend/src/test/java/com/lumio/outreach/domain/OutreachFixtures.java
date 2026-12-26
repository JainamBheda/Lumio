package com.lumio.outreach.domain;

import java.util.List;

/** A made-up candidate and listing for the drafting tests. */
public final class OutreachFixtures {

	private OutreachFixtures() {
	}

	public static OutreachFacts candidate() {
		return new OutreachFacts("Asha Rao", "B.Tech", "Computer Science", "VIT Vellore", 2025, 14,
				List.of("Java", "Spring Boot", "PostgreSQL", "React", "Docker"), List.of("Java", "Spring Boot", "PostgreSQL"),
				List.of(new OutreachFacts.Win("Reduced API response time by 40% by adding Redis caching", "Infosys", true,
								List.of("40%")),
						new OutreachFacts.Win("Built a campus placement portal used by 1,200 students", "PlaceMe", false,
								List.of("1,200")),
						new OutreachFacts.Win("Won first place at Smart India Hackathon 2024", "Smart India Hackathon", false,
								List.of())),
				List.of("Infosys"), List.of("Software Engineering Intern"), List.of("PlaceMe"), "Backend Engineer",
				"Northwind Labs", "Northwind Labs builds routing software used by delivery fleets in 40 cities.", null, 2026);
	}

	/** The same candidate with what their CV says about each job and project, and a listing that describes the work. */
	public static OutreachFacts detailed() {
		OutreachFacts f = candidate();
		return new OutreachFacts(f.candidateName(), f.degree(), f.fieldOfStudy(), f.institution(), f.graduationYear(),
				f.experienceMonths(), f.skills(), f.matchedSkills(), f.wins(), f.employers(), f.roles(), f.projects(),
				f.jobTitle(), f.company(), f.observation(), null, f.currentYear(),
				List.of(new OutreachFacts.Place("Infosys", true, "Software Engineering Intern", List.of("Java", "Spring Boot"),
								List.of("Wrote integration tests for the order service")),
						new OutreachFacts.Place("PlaceMe", false, null, List.of("React", "PostgreSQL"),
								List.of("Placement portal with separate views for students and recruiters"))),
				List.of("Design and maintain Java services that plan delivery routes on Kubernetes",
						"Review code with the rest of the backend team"), true);
	}

	/** Few facts: no name, degree, results or experience. */
	public static OutreachFacts sparse() {
		return new OutreachFacts(null, null, null, null, null, null, List.of("Python", "SQL"), List.of(), List.of(), List.of(),
				List.of(), List.of(), "Data Analyst", "Acme Retail", null, null, 2026);
	}

	public static OutreachFacts with(OutreachFacts f, String recipientName) {
		return new OutreachFacts(f.candidateName(), f.degree(), f.fieldOfStudy(), f.institution(), f.graduationYear(),
				f.experienceMonths(), f.skills(), f.matchedSkills(), f.wins(), f.employers(), f.roles(), f.projects(),
				f.jobTitle(), f.company(), f.observation(), recipientName, f.currentYear());
	}
}
