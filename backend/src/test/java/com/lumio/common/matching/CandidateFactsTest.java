package com.lumio.common.matching;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class CandidateFactsTest {

	@Test
	void studentsAndEntryLevelCandidatesAreFreshers() {
		assertThat(facts("STUDENT", 0, null).fresher()).isTrue();
		assertThat(facts("ENTRY", 8, "ENTRY").fresher()).isTrue();
		assertThat(facts("JUNIOR", 14, null).fresher()).isFalse();
		assertThat(facts("SENIOR", 90, null).fresher()).isFalse();
		assertThat(facts(null, null, null).fresher()).isFalse();
	}

	@Test
	void withoutDatedRolesTheirOwnAnswerAboutExperienceDecides() {
		assertThat(facts("ENTRY", null, null).fresher()).isTrue();
		assertThat(facts("ENTRY", null, "ENTRY").fresher()).isTrue();
		assertThat(facts("ENTRY", null, "MID_CAREER").fresher()).isFalse();
		// Known months outweigh the onboarding answer.
		assertThat(facts("ENTRY", 4, "EARLY_CAREER").fresher()).isTrue();
	}

	private static CandidateFacts facts(String seniority, Integer months, String band) {
		return new CandidateFacts(2026, null, null, band, "Pune", List.of(), List.of(), List.of(), List.of(), List.of(),
				false, months, Map.of(), seniority, List.of());
	}
}
