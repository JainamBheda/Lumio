package com.lumio.common.skills;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class SkillCatalogTest {

	@Test
	void namesASkillAgreesWithFindIncludingWhenAskedAgain() {
		List<String> names = List.of("Java", "Spring Boot microservices", "REST APIs", "Data Structures",
				"Problem Solving", "go", "Go", "Excel", "advanced Excel", "Kotlin Multiplatform", "", "   ",
				"x".repeat(300) + " Python");
		for (int round = 0; round < 2; round++) {
			for (String name : names) {
				assertThat(SkillCatalog.namesASkill(name)).as(name).isEqualTo(!SkillCatalog.find(name).isEmpty());
			}
		}
		assertThat(SkillCatalog.namesASkill(null)).isFalse();
	}

	@Test
	void aCandidatesOwnSkillIsFoundTheSameWayEachTime() {
		String text = "We use data structures daily. Strong problem-solving helps.";

		assertThat(SkillCatalog.locate(text, "Data Structures")).contains(7);
		assertThat(SkillCatalog.locate(text, "Data Structures")).contains(7);
		assertThat(SkillCatalog.locate(text, "Structures daily")).contains(12);
		assertThat(SkillCatalog.locate(text, "Problem Solving")).isEmpty();
	}
}
