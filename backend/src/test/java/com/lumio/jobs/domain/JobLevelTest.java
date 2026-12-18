package com.lumio.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class JobLevelTest {

	@Test
	void titleWordsComeFirst() {
		assertThat(JobLevel.of("intern", "FULL_TIME", 3)).isEqualTo(JobLevel.INTERN);
		assertThat(JobLevel.of("fresher", "FULL_TIME", null)).isEqualTo(JobLevel.ENTRY);
		assertThat(JobLevel.of("junior", "FULL_TIME", 4)).isEqualTo(JobLevel.JUNIOR);
		assertThat(JobLevel.of("senior", "FULL_TIME", 1)).isEqualTo(JobLevel.SENIOR);
	}

	@Test
	void rolesThatLeadPeopleOrAFunctionAreSenior() {
		for (String word : new String[] {"head", "director", "chief", "vice president", "vp", "avp", "team leader"}) {
			assertThat(JobLevel.of(word, "FULL_TIME", null)).as(word).isEqualTo(JobLevel.SENIOR);
		}
	}

	@Test
	void numberedLevelsAndManagersOfAreasAreReadFromTheTitle() {
		assertThat(JobLevel.of("level 2", "FULL_TIME", null)).isEqualTo(JobLevel.MID);
		assertThat(JobLevel.of("level 3", "FULL_TIME", 1)).isEqualTo(JobLevel.SENIOR);
		assertThat(JobLevel.of("engineering manager", "FULL_TIME", null)).isEqualTo(JobLevel.SENIOR);
		assertThat(JobLevel.of("solutions architect", "FULL_TIME", null)).isEqualTo(JobLevel.SENIOR);
		assertThat(JobLevel.of("manager", "FULL_TIME", null)).isNull();
	}

	@Test
	void internshipsAreInternRolesWhateverTheTitle() {
		assertThat(JobLevel.of(null, "INTERNSHIP", null)).isEqualTo(JobLevel.INTERN);
	}

	@Test
	void otherwiseTheYearsAskedDecide() {
		assertThat(JobLevel.of(null, "FULL_TIME", 0)).isEqualTo(JobLevel.ENTRY);
		assertThat(JobLevel.of(null, "FULL_TIME", 2)).isEqualTo(JobLevel.JUNIOR);
		assertThat(JobLevel.of(null, "FULL_TIME", 5)).isEqualTo(JobLevel.MID);
		assertThat(JobLevel.of(null, "FULL_TIME", 6)).isEqualTo(JobLevel.SENIOR);
		assertThat(JobLevel.of("manager", "FULL_TIME", 1)).isEqualTo(JobLevel.JUNIOR);
		assertThat(JobLevel.of(null, "UNKNOWN", null)).isNull();
	}
}
