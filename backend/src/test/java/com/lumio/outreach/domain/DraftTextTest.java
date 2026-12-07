package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DraftTextTest {

	@Test
	void readsTheSubjectLineAndTheBody() {
		DraftText text = DraftText.parse("Subject: Backend role at Acme\n\nHello Acme team,\n\nI'd like to apply.");

		assertThat(text.subject()).isEqualTo("Backend role at Acme");
		assertThat(text.body()).isEqualTo("Hello Acme team,\n\nI'd like to apply.");
	}

	@Test
	void toleratesFencesBoldMarkersAndAMissingSubject() {
		assertThat(DraftText.parse("```\n**Subject:** Hi there\n\nBody text here.\n```")).satisfies(text -> {
			assertThat(text.subject()).isEqualTo("Hi there");
			assertThat(text.body()).isEqualTo("Body text here.");
		});
		assertThat(DraftText.parse("Hello team,\nI'd like to apply.")).satisfies(text -> {
			assertThat(text.subject()).isNull();
			assertThat(text.body()).startsWith("Hello team,");
		});
	}

	@Test
	void anEmptyReplyIsNoDraft() {
		assertThat(DraftText.parse(null)).isNull();
		assertThat(DraftText.parse("   ")).isNull();
		assertThat(DraftText.parse("Subject: Only a subject")).isNull();
	}

	@Test
	void countsWordsTheWayAReaderWould() {
		assertThat(DraftText.words("I'm a B.Tech student; I cut latency by 40% at Acme & Co.")).isEqualTo(12);
		assertThat(DraftText.words("- one\n- two\n- three")).isEqualTo(3);
		assertThat(DraftText.words(null)).isZero();
	}
}
