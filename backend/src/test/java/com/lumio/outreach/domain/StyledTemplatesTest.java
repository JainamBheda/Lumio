package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class StyledTemplatesTest {

	private final StyledTemplates templates = new StyledTemplates();
	private final Grounding grounding = new Grounding();

	@ParameterizedTest
	@EnumSource(EmailStyle.class)
	void everyStyleFitsItsLengthAndPassesTheFactCheck(EmailStyle style) {
		OutreachFacts facts = OutreachFixtures.candidate();

		DraftText text = templates.write(style, facts);

		assertThat(text.words()).as(text.body()).isBetween(style.minWords(), style.maxWords());
		assertThat(grounding.problems(style, facts, text.subject(), text.body())).as(text.body()).isEmpty();
		assertThat(text.body()).doesNotContain("[", "]", "{", "}").startsWith("Hello Northwind Labs team,")
				.endsWith("Asha Rao");
		assertThat(text.subject()).isNotBlank().hasSizeLessThan(90);
	}

	@Test
	void namesOnlySkillsTheListingAsksForAndCitesResultsWhereTheyHappened() {
		DraftText text = templates.write(EmailStyle.GAP_PROOF, OutreachFixtures.candidate());

		assertThat(text.body()).contains("Your Backend Engineer listing asks for Java and Spring Boot.",
				"At Infosys, I reduced API response time by 40% by adding Redis caching.",
				"I'm Asha Rao, a B.Tech graduate in Computer Science from VIT Vellore (class of 2025).");
		assertThat(text.subject()).isEqualTo("Java and Spring Boot for your Backend Engineer role");
	}

	@Test
	void fieldNoteQuotesTheListingExactlyAndThreeWinsUsesThreeBullets() {
		OutreachFacts facts = OutreachFixtures.candidate();

		assertThat(templates.write(EmailStyle.FIELD_NOTE, facts).body())
				.contains("\"Northwind Labs builds routing software used by delivery fleets in 40 cities.\"");
		List<String> bullets = templates.write(EmailStyle.THREE_WINS, facts).body().lines()
				.filter(line -> line.startsWith("- ")).toList();
		assertThat(bullets).containsExactly("- Reduced API response time by 40% by adding Redis caching.",
				"- Built a campus placement portal used by 1,200 students.", "- Won first place at Smart India Hackathon 2024.");
	}

	@Test
	void greetsAKnownRecipientByFirstName() {
		DraftText text = templates.write(EmailStyle.FOUR_LINES, OutreachFixtures.with(OutreachFixtures.candidate(), "Priya Nair"));

		assertThat(text.body()).startsWith("Hi Priya,");
	}

	@Test
	void aNewRecipientGetsTheirOwnGreetingUnlessTheCandidateWroteOne() {
		String team = "Hello Northwind Labs team,\n\nI'm Asha.";

		assertThat(StyledTemplates.regreet(team, "Northwind Labs", "Priya Nair")).isEqualTo("Hi Priya,\n\nI'm Asha.");
		assertThat(StyledTemplates.regreet("Hi Priya,\n\nI'm Asha.", "Northwind Labs", null)).isEqualTo(team);
		assertThat(StyledTemplates.regreet("Hi Priya,\n\nI'm Asha.", "Northwind Labs", "Dr. Rahul Menon")).isEqualTo(team);
		assertThat(StyledTemplates.regreet("Dear hiring team,\n\nI'm Asha.", "Northwind Labs", "Priya Nair"))
				.isEqualTo("Dear hiring team,\n\nI'm Asha.");
		assertThat(StyledTemplates.regreet("", "Northwind Labs", "Priya")).isEmpty();
	}

	@Test
	void aStudentWhoHasNotGraduatedIsDescribedAsStudying() {
		OutreachFacts f = OutreachFixtures.candidate();
		OutreachFacts student = new OutreachFacts(f.candidateName(), f.degree(), f.fieldOfStudy(), f.institution(), 2027,
				f.experienceMonths(), f.skills(), f.matchedSkills(), f.wins(), f.employers(), f.roles(), f.projects(),
				f.jobTitle(), f.company(), f.observation(), null, 2026);

		assertThat(StyledTemplates.degreeClause(student))
				.isEqualTo("a B.Tech student in Computer Science at VIT Vellore, graduating in 2027");
	}

	@ParameterizedTest
	@EnumSource(EmailStyle.class)
	void withFewFactsItSaysLessRatherThanInventingAnything(EmailStyle style) {
		OutreachFacts facts = OutreachFixtures.sparse();

		DraftText text = templates.write(style, facts);

		assertThat(text.body()).doesNotContain("[", "]").startsWith("Hello Acme Retail team,");
		assertThat(grounding.problems(style, facts, text.subject(), text.body()))
				.allMatch(problem -> problem.contains("too short"));
		assertThat(text.words()).isLessThanOrEqualTo(style.maxWords());
	}
}
