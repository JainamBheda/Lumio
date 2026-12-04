package com.lumio.outreach.domain;

import java.util.List;

/** Drafts assembled from confirmed facts only, used without AI and when AI is unavailable. */
public final class DraftTemplates {

	public record Text(String subject, String body) { }

	public Text write(DraftType type, DraftFacts facts) {
		String name = present(facts.candidateName()) ? facts.candidateName() : "[Your name]";
		String role = facts.jobTitle() + " role at " + facts.company();
		String background = present(facts.degree())
				? "I am a " + facts.degree() + (facts.graduationYear() == null ? "" : " candidate, class of " + facts.graduationYear()) + ". "
				: "";
		String skills = facts.skills().isEmpty() ? ""
				: "My skills include " + join(facts.skills().stream().limit(5).toList()) + ". ";
		String project = facts.projects().isEmpty() ? "" : "One project I would be glad to discuss is " + facts.projects().get(0) + ". ";
		return switch (type) {
			case EMAIL -> new Text("Application: " + facts.jobTitle() + " - " + name,
					"Hello [Recipient name],\n\nI am writing to apply for the " + role + ". " + background + skills + project
							+ "\n\n[Say in one or two sentences why this role interests you.]\n\nThank you for your time.\n\n" + name);
			case COVER_LETTER -> new Text("Cover letter: " + facts.jobTitle(),
					"Dear Hiring Team,\n\nI would like to be considered for the " + role + ". " + background + "\n\n" + skills
							+ project + "\n\n[Say why this company and this role interest you.]\n\n"
							+ "[Give one example of work you have done that is relevant.]\n\nYours sincerely,\n" + name);
			case REFERRAL_REQUEST -> new Text("Referral request: " + facts.jobTitle(),
					"Hello [Name],\n\nI am applying for the " + role + " and wondered whether you would be comfortable referring me. "
							+ skills + "I understand completely if that is not possible.\n\nThank you,\n" + name);
			case LINKEDIN_NOTE -> new Text(null, clip("Hello [Name], I am interested in the " + role
					+ " and would like to connect to learn about your team. - " + name, 300));
			case FOLLOW_UP -> new Text("Following up: " + facts.jobTitle(),
					"Hello [Recipient name],\n\nI applied for the " + role + " and wanted to follow up. I remain interested and "
							+ "would be glad to share anything else that helps.\n\nThank you,\n" + name);
		};
	}

	private static String join(List<String> values) {
		if (values.size() == 1) return values.get(0);
		return String.join(", ", values.subList(0, values.size() - 1)) + " and " + values.get(values.size() - 1);
	}

	private static String clip(String value, int limit) {
		return value.length() <= limit ? value : value.substring(0, limit);
	}

	private static boolean present(String value) {
		return value != null && !value.isBlank();
	}
}
