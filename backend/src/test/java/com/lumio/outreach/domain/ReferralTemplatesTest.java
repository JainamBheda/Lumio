package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class ReferralTemplatesTest {

	private final ReferralTemplates templates = new ReferralTemplates();
	private final Grounding grounding = new Grounding();

	@Test
	void asksForTheRoleWithTheResultsAndSkillsThatFitTheListing() {
		DraftText text = templates.write(OutreachFixtures.candidate());

		assertThat(text.subject()).isEqualTo("Referral request: Backend Engineer at Northwind Labs");
		assertThat(text.body()).isEqualTo("""
				Hi [Name],

				I'm Asha Rao, a B.Tech graduate in Computer Science from VIT Vellore (class of 2025). I have 1 year of \
				experience, including work at Infosys.

				I'm applying for the Backend Engineer role at Northwind Labs, and I'm writing to ask whether you would be \
				open to referring me.

				Why I think I'm a good match:
				- I work with Java, Spring Boot and PostgreSQL, which the listing asks for.
				- At Infosys, I reduced API response time by 40% by adding Redis caching.
				- I built a campus placement portal used by 1,200 students.

				I can send you my CV and a short summary to paste into a referral form. If you'd rather not refer me, that's \
				completely fine, and thank you for reading this.

				Best regards,
				Asha Rao""");
	}

	@Test
	void everyRequestPassesTheFactCheckAndTheLengthRange() {
		for (OutreachFacts facts : List.of(OutreachFixtures.candidate(), OutreachFixtures.sparse(), longResults())) {
			DraftText text = templates.write(facts);
			String checked = text.body().replace(ReferralTemplates.GREETING, "Hi,");

			assertThat(grounding.referralProblems(facts, text.subject(), checked)).isEmpty();
			assertThat(text.words()).isBetween(ReferralTemplates.MIN_WORDS, ReferralTemplates.MAX_WORDS);
			// The only thing left to fill in is the person's name.
			assertThat(checked).doesNotContain("[", "null");
		}
	}

	@Test
	void sparseFactsMakeAShorterRequestThatInventsNothing() {
		String body = templates.write(OutreachFixtures.sparse()).body();

		assertThat(body).startsWith("Hi [Name],\n\nI'm applying for the Data Analyst role at Acme Retail")
				.contains("\n\nI work with Python and SQL.\n\n").endsWith("Best regards").doesNotContain("the listing asks for", "- ");
	}

	@Test
	void resultsThatNameTheSkillsAskedForComeFirst() {
		OutreachFacts f = OutreachFixtures.candidate();
		var java = new OutreachFacts.Win("Built a Java service on PostgreSQL", "Infosys", true, List.of());
		var lookalike = new OutreachFacts.Win("Ran a good Javanese dance show", null, false, List.of());
		OutreachFacts facts = with(f, List.of(lookalike, f.wins().get(0), java));

		assertThat(ReferralTemplates.relevant(facts)).containsExactly(java, lookalike);
		assertThat(ReferralTemplates.relevant(f)).containsExactly(f.wins().get(0), f.wins().get(1));
	}

	@Test
	void theListingGoesAboveTheSignOffAndOnlyAsAWebAddress() {
		String body = "Hi [Name],\n\nPlease refer me.\n\nBest regards,\nAsha Rao";

		assertThat(ReferralTemplates.withListing(body, " https://jobs.example/1 "))
				.isEqualTo("Hi [Name],\n\nPlease refer me.\n\nThe listing: https://jobs.example/1\n\nBest regards,\nAsha Rao");
		for (String unusable : new String[] {null, "", "mailto:jobs@acme.example", "javascript:alert(1)", "https://a b",
				"https://jobs.example/" + "x".repeat(600)}) {
			assertThat(ReferralTemplates.withListing(body, unusable)).isEqualTo(body);
		}
	}

	@Test
	void aWrittenRequestMayNotInventFactsOrClaimToKnowTheReader() {
		OutreachFacts facts = OutreachFixtures.candidate();
		String honest = templates.write(facts).body().replace(ReferralTemplates.GREETING, "Hi,");

		assertThat(problems(facts, honest)).isEmpty();
		assertThat(problems(facts, honest.replace("1,200", "5,000"))).isNotEmpty();
		assertThat(problems(facts, honest.replace("PostgreSQL", "Kubernetes"))).isNotEmpty();
		assertThat(problems(facts, honest.replace("at Infosys", "at Google"))).isNotEmpty();
		assertThat(problems(facts, honest + "\nSee https://asha.example")).isNotEmpty();
		for (String claim : List.of("As a fellow alumnus, I hope you can help.", "We both studied in Vellore.",
				"You may remember me.", "It has been a while since we spoke.", "We worked together on a project.")) {
			assertThat(problems(facts, honest + "\n" + claim)).as(claim).isNotEmpty();
		}
		// The candidate's own results may use the same words.
		OutreachFacts portal = with(facts, List.of(new OutreachFacts.Win("Built an alumni portal for old classmates", null,
				false, List.of())));
		assertThat(problems(portal, templates.write(portal).body().replace(ReferralTemplates.GREETING, "Hi,"))).isEmpty();
	}

	private List<String> problems(OutreachFacts facts, String body) {
		return grounding.referralProblems(facts, ReferralTemplates.subject(facts), body);
	}

	private static OutreachFacts longResults() {
		String details = " for the placement office and the student council so that every final year student could follow each "
				+ "drive from the first notice to the offer letter without asking anyone";
		return with(OutreachFixtures.candidate(), List.of(
				new OutreachFacts.Win("Built a campus portal" + details, "PlaceMe", false, List.of()),
				new OutreachFacts.Win("Designed a reminder service" + details, "PlaceMe", false, List.of())));
	}

	private static OutreachFacts with(OutreachFacts f, List<OutreachFacts.Win> wins) {
		return new OutreachFacts(f.candidateName(), f.degree(), f.fieldOfStudy(), f.institution(), f.graduationYear(),
				f.experienceMonths(), f.skills(), f.matchedSkills(), wins, f.employers(), f.roles(), f.projects(), f.jobTitle(),
				f.company(), f.observation(), f.recipientName(), f.currentYear());
	}
}
