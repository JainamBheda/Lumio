package com.lumio.common.matching;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.lumio.common.matching.TitleAliases.Family;

class TitleAliasesTest {

	@Test
	void levelsAndAbbreviationsAreRemovedBeforeComparing() {
		assertThat(TitleAliases.words("SDE-2")).containsExactly("software", "engineer");
		assertThat(TitleAliases.words("Software Developer II")).containsExactly("software", "engineer");
		assertThat(TitleAliases.words("Senior SWE (Remote, India)")).containsExactly("software", "engineer");
		assertThat(TitleAliases.words("Jr. Full-Stack Dev")).containsExactly("fullstack", "engineer");
	}

	@Test
	void titlesFallIntoFamilies() {
		assertThat(TitleAliases.family("SDE 1")).isEqualTo(Family.SOFTWARE);
		assertThat(TitleAliases.family("Backend Engineer (Java)")).isEqualTo(Family.BACKEND);
		assertThat(TitleAliases.family("Java Developer")).isEqualTo(Family.BACKEND);
		assertThat(TitleAliases.family("React Developer")).isEqualTo(Family.FRONTEND);
		assertThat(TitleAliases.family("MERN Stack Developer")).isEqualTo(Family.FULL_STACK);
		assertThat(TitleAliases.family("Android Developer")).isEqualTo(Family.MOBILE);
		assertThat(TitleAliases.family("SDET")).isEqualTo(Family.QA);
		assertThat(TitleAliases.family("Site Reliability Engineer")).isEqualTo(Family.DEVOPS);
		assertThat(TitleAliases.family("ML Engineer")).isEqualTo(Family.DATA_SCIENCE);
		assertThat(TitleAliases.family("Data Engineer")).isEqualTo(Family.DATA_ENGINEERING);
		assertThat(TitleAliases.family("Business Analyst")).isEqualTo(Family.DATA_ANALYST);
		assertThat(TitleAliases.family("UI/UX Designer")).isEqualTo(Family.DESIGN);
		assertThat(TitleAliases.family("Associate Product Manager")).isEqualTo(Family.PRODUCT);
		assertThat(TitleAliases.family("Digital Marketing Executive")).isEqualTo(Family.MARKETING);
		assertThat(TitleAliases.family("Business Development Associate")).isEqualTo(Family.SALES);
		assertThat(TitleAliases.family("HR Recruiter")).isEqualTo(Family.HR);
		assertThat(TitleAliases.family("Sales Engineer")).isNull();
		assertThat(TitleAliases.family("Intern")).isNull();
	}

	@Test
	void theSameRoleWrittenDifferentlyIsAStrongFit() {
		var fit = TitleAliases.fit("SDE-2, Payments", List.of("Software Engineer"));

		assertThat(fit.level()).isEqualTo("STRONG");
		assertThat(fit.target()).isEqualTo("Software Engineer");
		assertThat(TitleAliases.fit("Senior Java Developer", List.of("Java Developer")).level()).isEqualTo("STRONG");
		assertThat(TitleAliases.fit("Software Developer", List.of("Software Engineer")).value()).isEqualTo(1.0);
	}

	@Test
	void aRelatedFamilyIsPartial() {
		assertThat(TitleAliases.fit("Backend Developer", List.of("Software Engineer")).level()).isEqualTo("PARTIAL");
		assertThat(TitleAliases.fit("Data Analyst", List.of("Data Scientist")).level()).isEqualTo("PARTIAL");
	}

	@Test
	void anUnrelatedFamilyIsOffTargetButAnUnknownOneIsOnlyWeak() {
		assertThat(TitleAliases.fit("Digital Marketing Executive", List.of("Software Engineer")).level())
				.isEqualTo("OFF_TARGET");
		assertThat(TitleAliases.fit("Data Analyst", List.of("Frontend Developer")).level()).isEqualTo("OFF_TARGET");
		assertThat(TitleAliases.fit("Graduate Trainee", List.of("Software Engineer")).level()).isEqualTo("WEAK");
	}

	@Test
	void aBusinessRoleThatNamesSoftwareIsStillOffTargetForASoftwareEngineer() {
		List<String> target = List.of("Software Engineer");

		assertThat(TitleAliases.fit("Software Sales Executive", target).level()).isEqualTo("OFF_TARGET");
		assertThat(TitleAliases.fit("Business Development Executive - Software Solutions", target).level())
				.isEqualTo("OFF_TARGET");
		assertThat(TitleAliases.fit("Business Development Executive - Software Solutions", target).value()).isZero();
		assertThat(TitleAliases.fit("BD Associate (IT Services)", target).level()).isEqualTo("OFF_TARGET");
		assertThat(TitleAliases.fit("Partnerships Manager", target).level()).isEqualTo("OFF_TARGET");
		assertThat(TitleAliases.fit("Inside Sales Associate", target).level()).isEqualTo("OFF_TARGET");
	}

	@Test
	void onlyStrongAndPartialTitlesAreInRange() {
		List<String> target = List.of("Software Engineer");

		assertThat(TitleAliases.inRange(TitleAliases.fit("SDE-1", target))).isTrue();
		assertThat(TitleAliases.inRange(TitleAliases.fit("Backend Developer", target))).isTrue();
		assertThat(TitleAliases.inRange(TitleAliases.fit("Systems Engineer", target))).isTrue();
		assertThat(TitleAliases.inRange(TitleAliases.fit("Programmer Analyst Trainee", target))).isTrue();
		assertThat(TitleAliases.inRange(TitleAliases.fit("Graduate Trainee", target))).isFalse();
		assertThat(TitleAliases.inRange(TitleAliases.fit("Business Development Engineer", target))).isFalse();
		assertThat(TitleAliases.inRange(TitleAliases.fit("Digital Marketing Executive", target))).isFalse();
		assertThat(TitleAliases.inRange(null)).isFalse();
	}

	@Test
	void salesTitlesAreRecognised() {
		assertThat(TitleAliases.family("BDE - Edtech")).isEqualTo(Family.SALES);
		assertThat(TitleAliases.family("Admissions Counsellor")).isEqualTo(Family.SALES);
		assertThat(TitleAliases.family("Relationship Manager")).isEqualTo(Family.SALES);
		assertThat(TitleAliases.family("Pre-Sales Consultant")).isEqualTo(Family.SALES);
		assertThat(TitleAliases.family("Salesforce Developer")).isNotEqualTo(Family.SALES);
	}

	@Test
	void theBestOfSeveralTargetsCounts() {
		var fit = TitleAliases.fit("Data Analyst", List.of("Frontend Developer", "Data Analyst"));

		assertThat(fit.level()).isEqualTo("STRONG");
		assertThat(fit.target()).isEqualTo("Data Analyst");
	}

	@Test
	void noTargetsMeansNoComparison() {
		assertThat(TitleAliases.fit("Software Engineer", List.of())).isNull();
		assertThat(TitleAliases.fit("Software Engineer", List.of("Senior"))).isNull();
	}

	@Test
	void sharedWordsKeepATitleInRangeEvenAcrossFamilies() {
		// "Analyst" is half of the target, so a marketing analyst role is not ruled out for a data analyst.
		var fit = TitleAliases.fit("Marketing Analyst", List.of("Data Analyst"));

		assertThat(TitleAliases.family("Marketing Analyst")).isEqualTo(Family.MARKETING);
		assertThat(fit.level()).isEqualTo("PARTIAL");
		assertThat(TitleAliases.fit("Data Engineer", List.of("Data Analyst")).level()).isEqualTo("PARTIAL");
	}
}
