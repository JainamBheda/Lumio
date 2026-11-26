package com.lumio.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class CandidateProfileTest {
	@Test
	void completenessCountsOnlyRequiredFieldsAndMarksOptionalEducationDetailsAsOptional() {
		CandidateProfile draft = new CandidateProfile("Taylor", 2025, "BSc", "Computing", null, null,
				List.of(), List.of(), null, List.of(), 0);
		assertThat(draft.completenessPercent()).isEqualTo(50);
		assertThat(draft.complete()).isFalse();

		CandidateProfile complete = new CandidateProfile("Taylor", 2025, "BSc", "Computing", null, null,
				List.of("Engineer"), List.of("FULL_TIME"), "ENTRY", List.of("REMOTE"), 2);
		assertThat(complete.completenessPercent()).isEqualTo(100);
		assertThat(complete.complete()).isTrue();
	}
}
