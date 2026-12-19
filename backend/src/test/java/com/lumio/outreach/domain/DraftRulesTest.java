package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class DraftRulesTest {

	private static final DraftFacts FACTS = new DraftFacts("Asha Rao", "B.Tech", 2026, List.of("Java", "SQL"),
			List.of("Placement Portal"), "Java Developer", "Acme");

	private final DraftGuard guard = new DraftGuard();

	@Test
	void ordinaryHonestWordingIsAccepted() {
		assertThat(guard.problems(DraftType.EMAIL, FACTS,
				"Hello [Recipient name], I am a B.Tech student graduating in 2026. I built Placement Portal with Java and SQL, "
						+ "and I would love to be considered for the Java Developer role.")).isEmpty();
	}

	@Test
	void inventedSkillsFiguresContactsAndRelationshipsAreRejected() {
		assertThat(guard.problems(DraftType.EMAIL, FACTS, "I know Java and Kubernetes well and want this role.")).isNotEmpty();
		assertThat(guard.problems(DraftType.EMAIL, FACTS, "My project served 5000 students every day.")).isNotEmpty();
		assertThat(guard.problems(DraftType.EMAIL, FACTS, "Please reach me at asha@example.com for details.")).isNotEmpty();
		assertThat(guard.problems(DraftType.EMAIL, FACTS, "As we discussed last week, I am applying.")).isNotEmpty();
		assertThat(guard.problems(DraftType.EMAIL, FACTS, "I have several years of experience in Java.")).isNotEmpty();
		assertThat(guard.problems(DraftType.LINKEDIN_NOTE, FACTS, "Java ".repeat(100))).isNotEmpty();
	}

	@Test
	void everyTemplatePassesTheSameRules() {
		var templates = new DraftTemplates();
		for (DraftType type : DraftType.values()) {
			// Written by ReferralTemplates, from more facts and under its own check.
			if (type == DraftType.REFERRAL_REQUEST) continue;
			var text = templates.write(type, FACTS);

			assertThat(guard.problems(type, FACTS, text.body())).as(type.name()).isEmpty();
		}
	}
}
