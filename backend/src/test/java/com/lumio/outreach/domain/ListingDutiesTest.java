package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class ListingDutiesTest {

	@Test
	void linesAboutTheCandidatesSkillsComeFirstAndAreQuotedAsWritten() {
		assertThat(ListingReader.duties(List.of("Work closely with product and design teams.",
				"Build and maintain REST APIs in Java and Go."), List.of("Java"), 4))
				.containsExactly("Build and maintain REST APIs in Java and Go", "Work closely with product and design teams");
	}

	@Test
	void requirementsHeadingsAndHiringNotesAreNotDuties() {
		assertThat(ListingReader.duties(List.of("We're looking for a principal engineer with a passion for problems",
				"Strategic Leadership: Develop and execute the company's strategy", "Strong knowledge of Java and Spring Boot is needed",
				"Write code with 3 years of experience in Java", "Send your application to jobs@example.com today please",
				"Too short", "Develop [team] dashboards for every sales region"), List.of("Java"), 4)).isEmpty();
	}
}
