package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class GroundingTest {

	private static final String GREETING = "Hello Northwind Labs team,\n\n";
	private static final String SIGN_OFF = "\n\nBest regards,\nAsha Rao";
	/** Honest filler that brings a short test body into the style's length. */
	private static final String PADDING = " I'd be glad to walk you through any of this work in more detail, and to answer "
			+ "questions about how I approach problems, how I test what I build and how I learn a new codebase. I'm looking "
			+ "for a team where I can keep learning while shipping work that people use. Thank you for reading, and for "
			+ "considering my application for the Backend Engineer role. If it has already been filled, I'd still be "
			+ "grateful to hear about similar openings on the team in the coming months. I can start with whatever helps most, "
			+ "and I like to agree early on what a good result looks like. I ask when something is unclear, and I write "
			+ "down what I find so that the next person can use it.";

	private final Grounding grounding = new Grounding();
	private final OutreachFacts facts = OutreachFixtures.candidate();

	private List<String> check(String middle) {
		return grounding.problems(EmailStyle.STRAIGHT_PITCH, facts, "Application for Backend Engineer",
				GREETING + middle + PADDING + SIGN_OFF);
	}

	@Test
	void acceptsAnEmailThatOnlyRestatesConfirmedFacts() {
		assertThat(check("I'm Asha Rao, a B.Tech graduate from VIT Vellore. At Infosys, I reduced API response time by "
				+ "40% by adding Redis caching. I have 1 year of experience and I work with Java and Spring Boot.")).isEmpty();
	}

	@Test
	void refusesAFigureThatIsNotInTheFacts() {
		assertThat(check("At Infosys, I reduced API response time by 60% by adding Redis caching."))
				.contains("It included a figure that isn't in your details.");
	}

	@Test
	void refusesARealFigureMovedToADifferentClaim() {
		assertThat(check("My code review process now handles 1,200 requests a day."))
				.contains("It used a figure from your details in a different claim.");
	}

	@Test
	void refusesExperienceTheProfileDoesNotShow() {
		assertThat(check("I have 3 years of experience building backend services."))
				.contains("It stated an amount of experience that differs from your profile.");
	}

	@Test
	void refusesSkillsTheCandidateHasNotConfirmed() {
		assertThat(check("I work with Java and Kubernetes every day."))
				.contains("It mentioned a skill you haven't confirmed.");
	}

	@Test
	void refusesAchievementsAndOrganisationsThatAreNotInTheFacts() {
		assertThat(check("I led the migration of a billing system to microservices."))
				.contains("It claimed an achievement that isn't in your details.");
		assertThat(check("Before this I spent a summer at Globex Corporation on their search team."))
				.contains("It named an organisation that isn't in your details.");
	}

	@Test
	void refusesRelationshipsPlaceholdersAndContactDetails() {
		assertThat(check("As we discussed last week, I am keen on the role.")).contains("It claimed a relationship or a referral.");
		assertThat(check("I'd like to apply, [Hiring Manager].")).contains("It left a placeholder to fill in.");
		assertThat(check("Reach me at asha@example.com any time.")).contains("It included contact details or links.");
	}

	@Test
	void sayingYouHaveNotWorkedTogetherIsNotClaimingToKnowSomeone() {
		assertThat(check("I know we haven't worked together, so I can send my CV first.")).isEmpty();
		assertThat(check("We have never met, and I'd still like to ask.")).isEmpty();
		assertThat(check("We worked together last summer.")).contains("It claimed a relationship or a referral.");
		assertThat(check("We haven't worked together, but we met in Pune.")).contains("It claimed a relationship or a referral.");
	}

	@Test
	void theWordIAfterAnEmployerIsNotPartOfItsName() {
		assertThat(check("At Infosys I reduced API response time by 40% by adding Redis caching.")).isEmpty();
		assertThat(check("At Globex I reduced API response time by 40% by adding Redis caching."))
				.contains("It named an organisation that isn't in your details.");
	}

	@Test
	void aConfirmedSkillOfTwoWordsIsNotAClaimToAnother() {
		OutreachFacts f = facts;
		OutreachFacts embedded = new OutreachFacts(f.candidateName(), f.degree(), f.fieldOfStudy(), f.institution(),
				f.graduationYear(), f.experienceMonths(), List.of("Embedded C", "Python", "Git"), List.of(), f.wins(), f.employers(),
				f.roles(), f.projects(), f.jobTitle(), f.company(), f.observation(), null, f.currentYear());
		String unconfirmed = "It mentioned a skill you haven't confirmed.";

		assertThat(skillProblems(embedded, "I work with Embedded C, Python and Git.")).doesNotContain(unconfirmed);
		assertThat(skillProblems(embedded, "I work with Embedded C, C, Python and Git.")).contains(unconfirmed);
		assertThat(skillProblems(embedded, "I work with Embedded C, Python and Kubernetes.")).contains(unconfirmed);
	}

	private List<String> skillProblems(OutreachFacts about, String sentence) {
		return grounding.problems(EmailStyle.STRAIGHT_PITCH, about, "Hello", GREETING + sentence + PADDING + SIGN_OFF);
	}

	@Test
	void refusesHavingWorkedAtTheEmployerItIsWrittenTo() {
		String claimed = "It said you have worked at this employer.";
		String company = facts.company();

		assertThat(check("At " + company + ", I worked with Java.")).contains(claimed);
		assertThat(check("I have worked at " + company + " before.")).contains(claimed);
		assertThat(check("At " + company + ", I would like to keep working with Java.")).doesNotContain(claimed);
		assertThat(check("I'm applying for the Backend Engineer role at " + company + ". I work with Java.")).doesNotContain(claimed);
	}

	@Test
	void aConfirmedResultAtTheEmployerMayBeMentioned() {
		OutreachFacts visitor = new OutreachFacts("Asha Rao", "B.Sc", null, null, 2025, null, List.of("Hematology"), List.of(),
				List.of(new OutreachFacts.Win("Built a sample tracker at an open day", "Northwind Labs", false, List.of())),
				List.of(), List.of(), List.of(), "Lab Assistant", "Northwind Labs", null, null, 2026);

		assertThat(skillProblems(visitor, "At Northwind Labs, I built a sample tracker at an open day."))
				.doesNotContain("It said you have worked at this employer.");
	}

	@Test
	void aRoleCalledCertifiedIsNotAClaimToBeCertified() {
		OutreachFacts lab = new OutreachFacts("Asha Rao", "B.Sc", null, null, 2025, null, List.of("Hematology"),
				List.of("Hematology"), List.of(), List.of(), List.of(), List.of(), "Certified Lab Scientist", "Northwind Labs",
				null, null, 2026);
		String claimed = "It claimed an achievement that isn't in your details.";

		assertThat(skillProblems(lab, "I'm applying for the Certified Lab Scientist role.")).doesNotContain(claimed);
		assertThat(skillProblems(lab, "I'm a Certified Lab Scientist.")).contains(claimed);
		assertThat(skillProblems(lab, "As a Certified Lab Scientist, I work with care.")).contains(claimed);
		assertThat(skillProblems(lab, "I'm applying for the Certified Lab Scientist role and I'm certified.")).contains(claimed);
	}

	@Test
	void aQuotedListingSentenceIsNotTheCandidatesClaim() {
		String quote = "Your listing says: \"" + facts.observation() + "\" That is the kind of work I want to do.";

		assertThat(grounding.problems(EmailStyle.FIELD_NOTE, facts, "About your Backend Engineer listing",
				GREETING + quote + PADDING + SIGN_OFF)).isEmpty();
	}

	@Test
	void aQuotedDutyIsNotAClaimButNamingItsSkillsAsYourOwnIs() {
		OutreachFacts detailed = OutreachFixtures.detailed();
		String unconfirmed = "It mentioned a skill you haven't confirmed.";
		String quote = "Your listing says \"" + detailed.duties().get(0) + "\". I already work with Java.";

		assertThat(grounding.problems(EmailStyle.STRAIGHT_PITCH, detailed, "Hello", GREETING + quote + PADDING + SIGN_OFF)).isEmpty();
		assertThat(skillProblems(detailed, "I plan delivery routes on Kubernetes.")).contains(unconfirmed);
	}

	@Test
	void checksLengthAndTheThreeWinsFormat() {
		assertThat(grounding.problems(EmailStyle.FOUR_LINES, facts, "Hi", GREETING + "I'd like to apply." + PADDING + PADDING
				+ SIGN_OFF)).contains("It was too long for this style.");
		assertThat(grounding.problems(EmailStyle.THREE_WINS, facts, "Hi", GREETING + "I'd like to apply." + PADDING + SIGN_OFF))
				.contains("It didn't use the Three wins format.");
		assertThat(grounding.problems(EmailStyle.GAP_PROOF, facts, "Hi", "")).containsExactly("The draft was empty.");
	}
}
