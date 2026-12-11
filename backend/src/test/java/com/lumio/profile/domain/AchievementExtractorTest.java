package com.lumio.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class AchievementExtractorTest {

	private final AchievementExtractor extractor = new AchievementExtractor();

	@Test
	void findsTheMeasurableResultsALineStates() {
		assertThat(AchievementExtractor.metrics("Cut API latency by 40% for 10k+ users")).containsExactly("40%", "10k+ users");
		assertThat(AchievementExtractor.metrics("Made checkout 3x faster")).containsExactly("3x");
		assertThat(AchievementExtractor.metrics("Saved ₹2 lakh a year and $15k in cloud spend"))
				.contains("₹2 lakh", "$15k");
		assertThat(AchievementExtractor.metrics("Ranked top 5 of 300 teams; AIR 1200 in GATE"))
				.contains("top 5", "300 teams", "AIR 1200");
		assertThat(AchievementExtractor.metrics("Won 2nd place at Smart India Hackathon")).containsExactly("2nd place");
	}

	@Test
	void yearsAndScreenSizesAreNotResults() {
		assertThat(AchievementExtractor.metrics("Worked on dashboards in 2023")).isEmpty();
		assertThat(AchievementExtractor.metrics("Rendered 1920x1080 frames")).isEmpty();
	}

	@Test
	void keepsNotableLinesAndOnlyMeasurableResponsibilitiesWithMeasurableOnesFirst() {
		var found = extractor.extract(List.of(
				new AchievementExtractor.Line("Dean's list for academic excellence", "Achievement", true),
				new AchievementExtractor.Line("Wrote unit tests", "Experience · Intern at Acme", false),
				new AchievementExtractor.Line("Reduced build time by 35%", "Experience · Intern at Acme", false)));
		assertThat(found).extracting(AchievementExtractor.Achievement::text)
				.containsExactly("Reduced build time by 35%", "Dean's list for academic excellence");
		assertThat(found.get(0).measurable()).isTrue();
		assertThat(found.get(0).origin()).isEqualTo("Experience · Intern at Acme");
	}

	@Test
	void duplicatesAreKeptOnceAndTheListIsCapped() {
		List<AchievementExtractor.Line> lines = new ArrayList<>();
		lines.add(new AchievementExtractor.Line("Grew signups by 20%", "Project · A", true));
		lines.add(new AchievementExtractor.Line("grew  signups by 20%", "Project · B", true));
		for (int i = 0; i < 30; i++) lines.add(new AchievementExtractor.Line("Award number " + i, "Achievement", true));
		var found = extractor.extract(lines);
		assertThat(found).hasSize(AchievementExtractor.MAX_ACHIEVEMENTS);
		assertThat(found).filteredOn(a -> a.text().toLowerCase().contains("signups")).hasSize(1);
	}

	@Test
	void identifiersAreStableAndIgnoreCase() {
		assertThat(AchievementExtractor.id("Led a team of 4")).isEqualTo(AchievementExtractor.id(" led a TEAM of 4 "))
				.hasSize(12).matches("[0-9a-f]{12}");
	}
}
