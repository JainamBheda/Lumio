package com.lumio.resume.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class ReadinessRubricTest {

	private static final String BULLET = "Built a REST API in Java for the college placement portal";

	private final ReadinessRubric rubric = new ReadinessRubric();

	@Test
	void weightsAreTheStoredOnes() {
		var report = rubric.assess(new ReadinessRubric.Input(facts(List.of("Java"), List.of(BULLET)), List.of("Java")));

		assertThat(report.version()).isEqualTo("readiness-v1");
		assertThat(report.dimensions()).extracting(ReadinessRubric.Dimension::weight).containsExactly(20, 25, 20, 15, 10, 10);
		assertThat(report.dimensions().stream().mapToInt(ReadinessRubric.Dimension::weight).sum()).isEqualTo(100);
	}

	@Test
	void listingUnsupportedSkillsNeverRaisesTheScore() {
		int honest = dimension(facts(List.of("Java"), List.of(BULLET)), null, "skills").percent();
		var stuffed = dimension(facts(List.of("Java", "Kubernetes", "AWS", "Docker", "Redis", "Kafka", "Terraform", "Go"),
				List.of(BULLET)), null, "skills");

		assertThat(stuffed.percent()).isLessThan(100);
		assertThat(stuffed.deductions()).singleElement()
				.satisfies(item -> assertThat(item.evidence()).contains("Kubernetes").doesNotContain("Java"));
		assertThat(honest).isPositive();
	}

	@Test
	void vagueBulletsAreQuotedWithoutAskingForInventedNumbers() {
		var evidence = dimension(facts(List.of("Java"), List.of(BULLET, "Worked on backend")), null, "evidence");

		assertThat(evidence.percent()).isEqualTo(50);
		assertThat(evidence.deductions()).singleElement().satisfies(item -> {
			assertThat(item.evidence()).isEqualTo("Worked on backend");
			assertThat(item.message()).contains("only if it is true");
		});
	}

	@Test
	void keywordCoverageNeedsATargetJobAndNamesWhatIsAbsent() {
		var facts = facts(List.of("Java"), List.of(BULLET));

		assertThat(dimension(facts, null, "keywords").percent()).isNull();
		var targeted = dimension(facts, List.of("Java", "SQL"), "keywords");
		assertThat(targeted.percent()).isEqualTo(50);
		assertThat(targeted.deductions().get(0).evidence()).isEqualTo("SQL");
	}

	@Test
	void writingProblemsAreDetected() {
		var writing = dimension(facts(List.of("Java"), List.of("I built the portal with my team", "I built the portal with my team two")),
				null, "writing");

		assertThat(writing.percent()).isLessThan(100);
		assertThat(writing.deductions()).isNotEmpty();
	}

	@Test
	void theSameFactsGiveTheSameReportAndStableRecommendationKeys() {
		var input = new ReadinessRubric.Input(facts(List.of("Java", "SQL"), List.of("Worked on backend")), null);

		assertThat(rubric.assess(input)).isEqualTo(rubric.assess(input));
	}

	private ReadinessRubric.Dimension dimension(ReadinessRubric.Facts facts, List<String> jobSkills, String key) {
		return rubric.assess(new ReadinessRubric.Input(facts, jobSkills)).dimensions().stream()
				.filter(d -> d.key().equals(key)).findFirst().orElseThrow();
	}

	private static ReadinessRubric.Facts facts(List<String> skills, List<String> bullets) {
		return new ReadinessRubric.Facts(true, true, true,
				List.of(new ReadinessRubric.Study("B.Tech", "Example Institute", "2022", "2026")),
				List.of(new ReadinessRubric.Entry("Intern", bullets, List.of())), List.of(), skills, List.of("2022", "2026"));
	}
}
