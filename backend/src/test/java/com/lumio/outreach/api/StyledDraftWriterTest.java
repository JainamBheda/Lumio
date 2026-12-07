package com.lumio.outreach.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.lumio.outreach.domain.EmailStyle;
import com.lumio.outreach.domain.OutreachFixtures;

class StyledDraftWriterTest {

	@Test
	void theModelNeverSeesWhoTheEmailIsFor() {
		String prompt = StyledDraftWriter.prompt(EmailStyle.GAP_PROOF,
				OutreachFixtures.with(OutreachFixtures.candidate(), "Priya Nair"), List.of());

		assertThat(prompt).doesNotContain("Priya").doesNotContain("RECIPIENT");
		assertThat(StyledDraftWriter.SYSTEM_PROMPT).contains("[[GREETING]]");
	}

	@Test
	void lumioWritesTheGreetingWhateverTheModelPutFirst() {
		String hi = "Hi Priya,";

		assertThat(StyledDraftWriter.withGreeting("[[GREETING]]\n\nI'm Asha.", hi)).isEqualTo("Hi Priya,\n\nI'm Asha.");
		assertThat(StyledDraftWriter.withGreeting("[[GREETING]] I'm Asha.\nMore.", hi)).isEqualTo("Hi Priya,\n\nI'm Asha.\nMore.");
		assertThat(StyledDraftWriter.withGreeting("Dear Hiring Manager,\n\nI'm Asha.", hi)).isEqualTo("Hi Priya,\n\nI'm Asha.");
		assertThat(StyledDraftWriter.withGreeting("Hello Rahul,\nI'm Asha.", hi)).isEqualTo("Hi Priya,\n\nI'm Asha.");
		assertThat(StyledDraftWriter.withGreeting("I'm Asha, a B.Tech graduate.", hi))
				.isEqualTo("Hi Priya,\n\nI'm Asha, a B.Tech graduate.");
	}
}
