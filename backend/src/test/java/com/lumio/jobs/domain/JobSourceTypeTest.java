package com.lumio.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class JobSourceTypeTest {

	@ParameterizedTest
	@EnumSource(names = {"GREENHOUSE", "LEVER", "ASHBY", "WORKABLE", "RECRUITEE", "PERSONIO", "KEKA"})
	void boardsReadInAFewRequestsSyncEveryTwoHours(JobSourceType type) {
		assertThat(type.defaultIntervalSeconds()).isEqualTo(7200);
	}

	/** Workday and SmartRecruiters need a request per opening, and Jooble allows 100 requests a day. */
	@ParameterizedTest
	@EnumSource(names = {"WORKDAY", "SMARTRECRUITERS", "ZOHO_RECRUIT", "ORACLE", "JOBICY", "REMOTE_OK", "ADZUNA", "JOOBLE", "CAREERS_PAGE"})
	void costlierSourcesKeepSixHours(JobSourceType type) {
		assertThat(type.defaultIntervalSeconds()).isEqualTo(21_600);
	}

	@Test
	void noIntervalIsShorterThanTheHourEverySourceMustKeep() {
		for (JobSourceType type : JobSourceType.values()) assertThat(type.defaultIntervalSeconds()).isGreaterThanOrEqualTo(3600);
	}

	@ParameterizedTest
	@EnumSource(JobSourceType.class)
	void everyFeedAndOnlyAFeedIsCredited(JobSourceType type) {
		assertThat(type.credit() != null).isEqualTo(type.feed());
	}
}
