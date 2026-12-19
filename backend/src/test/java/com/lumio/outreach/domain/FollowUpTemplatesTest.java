package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

/** Every name here is made up. */
class FollowUpTemplatesTest {

	private static final Instant SENT = Instant.parse("2026-12-07T20:00:00Z");
	private final FollowUpTemplates templates = new FollowUpTemplates();

	@Test
	void theFirstSaysWhenTheyWroteAndAddsAResultTheFirstEmailLeftOut() {
		OutreachFacts facts = OutreachFixtures.candidate();
		OutreachFacts.Win told = facts.wins().get(0);
		OutreachFacts.Win untold = facts.wins().get(1);

		DraftText text = templates.write(facts, "About the role", "Hello,\n\n" + told.text() + "\n\nBest", SENT, 1);

		assertThat(text.subject()).isEqualTo("Re: About the role");
		// 20:00 UTC on the 7th is the 8th in India, where the candidate is.
		assertThat(text.body()).startsWith(StyledTemplates.greeting(facts)).contains("I wrote to you on 8 December about the "
				+ facts.jobTitle() + " role at " + facts.company()).endsWith("Best regards,\n" + facts.candidateName());
		assertThat(lower(text.body())).contains(core(untold)).doesNotContain(core(told));
		assertThat(DraftText.words(text.body())).isLessThan(100);
	}

	@Test
	void theSecondSaysItIsTheLastAndClaimsNothing() {
		OutreachFacts facts = OutreachFixtures.candidate();

		DraftText text = templates.write(facts, "Re: About the role", "", SENT, 2);

		assertThat(text.subject()).as("one Re: is enough").isEqualTo("Re: About the role");
		assertThat(text.body()).contains("8 December", "I won't write about it again.");
		facts.wins().forEach(win -> assertThat(lower(text.body())).doesNotContain(core(win)));
	}

	@Test
	void withFewFactsItStillReadsWhole() {
		DraftText text = templates.write(OutreachFixtures.sparse(), "About the role", null, SENT, 1);

		assertThat(text.body()).contains("Is the role still open?").endsWith("Best regards").doesNotContain("null");
	}

	@Test
	void followUpsAreSpacedAndEnd() {
		FollowUpPolicy policy = new FollowUpPolicy(2, Duration.ofDays(5));

		assertThat(policy.nextFrom(SENT, 0)).contains(SENT.plus(Duration.ofDays(5)));
		assertThat(policy.nextFrom(SENT, 1)).contains(SENT.plus(Duration.ofDays(5)));
		assertThat(policy.nextFrom(SENT, 2)).isEmpty();
		assertThat(policy.nextFrom(null, 0)).isEmpty();
		assertThat(new FollowUpPolicy(0, Duration.ofDays(5)).nextFrom(SENT, 0)).as("switched off").isEmpty();
	}

	/** A result without its first word's capital or the closing stop, as it may read inside a sentence. */
	private static String core(OutreachFacts.Win win) {
		return lower(win.text()).replaceAll("[.!?]+$", "");
	}

	private static String lower(String text) {
		return text.toLowerCase(java.util.Locale.ROOT);
	}
}
