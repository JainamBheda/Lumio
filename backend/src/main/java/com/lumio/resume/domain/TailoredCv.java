package com.lumio.resume.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * A CV built from the candidate's confirmed facts and ordered for one listing. {@code changes} says what moved, and
 * {@code missing} names what the listing asks for that the confirmed CV doesn't mention: those are never written in.
 */
public record TailoredCv(String fullName, String headline, List<String> contact, String summary, List<String> skills, List<Entry> experience,
		List<Entry> projects, List<Entry> education, List<String> certifications, List<String> achievements,
		List<String> matched, List<String> missing, List<String> changes) {

	/** One job, project or course. {@code detail} is the line under the title; {@code technologies} is empty when none. */
	public record Entry(String title, String detail, String dates, List<String> bullets, List<String> technologies,
			List<String> links) { }

	public record Section(String heading, List<Entry> entries, List<String> lines) { }

	/** The sections in print order, without empty ones. The PDF, the Word file and the preview all use this order. */
	public List<Section> sections() {
		List<Section> sections = new ArrayList<>();
		if (summary != null) sections.add(new Section("Summary", List.of(), List.of(summary)));
		if (!skills.isEmpty()) sections.add(new Section("Skills", List.of(), List.of(String.join(", ", skills))));
		if (!experience.isEmpty()) sections.add(new Section("Experience", experience, List.of()));
		if (!projects.isEmpty()) sections.add(new Section("Projects", projects, List.of()));
		if (!education.isEmpty()) sections.add(new Section("Education", education, List.of()));
		if (!certifications.isEmpty()) sections.add(new Section("Certifications", List.of(), certifications));
		if (!achievements.isEmpty()) sections.add(new Section("Achievements", List.of(), achievements));
		return sections;
	}
}
