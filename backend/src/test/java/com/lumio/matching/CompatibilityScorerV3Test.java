package com.lumio.matching;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.JobRequirements;
import com.lumio.common.matching.JobRequirements.Importance;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.common.matching.MatchLabels;
import com.lumio.common.matching.MatchWeights;
import com.lumio.matching.api.MatchService;

/** Title, experience and skills signals, labels and the off-target cap of match-v3 and match-v4. */
class CompatibilityScorerV3Test {

	private final MatchService matching = new MatchService(MatchWeights.defaults());

	@Test
	void titleAliasesCountAsTheSameRole() {
		var result = matching.evaluate(job("SDE-2", null, skills()), candidate(List.of("Software Engineer"), 24, "Java"));

		assertThat(result.signals().title().fit()).isEqualTo("STRONG");
		assertThat(result.signals().title().detail()).contains("Software Engineer");
		assertThat(component(result, "Job title")).isEqualTo(100);
	}

	@Test
	void aRoleOutsideTheTargetTitlesGetsNoLabelAndSaysWhy() {
		var result = matching.evaluate(job("Digital Marketing Executive", null, skills("Java")),
				candidate(List.of("Software Engineer"), 24, "Java"));

		assertThat(result.score()).isNotNull();
		assertThat(result.label()).isNull();
		assertThat(result.signals().title().fit()).isEqualTo("OFF_TARGET");
		assertThat(result.explanation()).contains("outside the job titles");
	}

	@Test
	void aSalesRoleNamingSoftwareGetsNoLabelEvenWithMatchingSkills() {
		var result = matching.evaluate(job("Business Development Executive - Software Sales", null, skills("Java")),
				candidate(List.of("Software Engineer"), 24, "Java"));

		assertThat(result.label()).isNull();
		assertThat(result.signals().title().fit()).isEqualTo("OFF_TARGET");
		assertThat(component(result, "Job title")).isZero();
	}

	@Test
	void aLooselyRelatedTitleIsLeftOutOfMatches() {
		var result = matching.evaluate(job("Graduate Trainee", null, skills("Java")),
				candidate(List.of("Software Engineer"), 24, "Java"));

		assertThat(result.score()).isNotNull();
		assertThat(result.label()).isNull();
		assertThat(result.signals().title().fit()).isEqualTo("WEAK");
		assertThat(result.explanation()).contains("doesn't clearly match");
	}

	@Test
	void withoutTargetTitlesSkillsAloneStillEarnALabel() {
		var result = matching.evaluate(job("Graduate Trainee", null, skills("Java")), candidate(List.of(), 24, "Java"));

		assertThat(result.label()).isNotNull();
	}

	@Test
	void experienceIsComparedWithTheYearsAsked() {
		assertThat(experience(2, 4, 36).fit()).isEqualTo("MEETS");
		assertThat(experience(2, 4, 12).fit()).isEqualTo("CLOSE");
		assertThat(experience(3, null, 0).fit()).isEqualTo("BELOW");
		assertThat(experience(1, 3, 96).fit()).isEqualTo("ABOVE");
		assertThat(experience(2, 4, 36).detail()).isEqualTo("Asks for 2–4 years; you have 3 years.");
		assertThat(experience(0, null, 0).detail()).isEqualTo("Asks for no prior experience; you have none outside internships.");
	}

	@Test
	void meetingTheMinimumScoresHigherThanFallingShort() {
		int meets = component(matching.evaluate(job("Software Engineer", exp(2, null), skills("Java")),
				candidate(List.of("Software Engineer"), 30, "Java")), "Experience");
		int short1 = component(matching.evaluate(job("Software Engineer", exp(2, null), skills("Java")),
				candidate(List.of("Software Engineer"), 12, "Java")), "Experience");
		int short2 = component(matching.evaluate(job("Software Engineer", exp(2, null), skills("Java")),
				candidate(List.of("Software Engineer"), 0, "Java")), "Experience");

		assertThat(meets).isEqualTo(100);
		assertThat(short1).isEqualTo(50);
		assertThat(short2).isZero();
	}

	@Test
	void anUnstatedExperienceRequirementIsLeftOutAndTheRestRescaled() {
		var result = matching.evaluate(job("Software Engineer", null, skills("Java")),
				candidate(List.of("Software Engineer"), 24, "Java"));

		assertThat(result.signals().experience().fit()).isEqualTo("UNKNOWN");
		assertThat(result.scoreBreakdown()).extracting(MatchAssessment.ScoreComponent::name).doesNotContain("Experience");
		assertThat(result.missingData()).anyMatch(item -> item.startsWith("Experience:"));
		assertThat(result.score()).isEqualTo(100);
		assertThat(result.label()).isEqualTo("STRONG");
	}

	@Test
	void skillsCountRequiredAndPreferredAsXOfY() {
		var listing = List.of(skill("Java", Importance.REQUIRED), skill("SQL", Importance.REQUIRED),
				skill("Docker", Importance.REQUIRED), skill("AWS", Importance.PREFERRED), skill("Git", Importance.MENTIONED));
		var result = matching.evaluate(job("Software Engineer", null, listing),
				candidate(List.of("Software Engineer"), 24, "Java", "AWS"));

		var skills = result.signals().skills();
		assertThat(skills.matched()).isEqualTo(2);
		assertThat(skills.total()).isEqualTo(4);
		assertThat(skills.detail()).isEqualTo("2 of 4 skills the listing names.");
		// 1 + 0.5 of 3 + 0.5 + 0.5 possible
		assertThat(component(result, "Skills")).isEqualTo(38);
		assertThat(result.missingSkills()).containsExactly("SQL", "Docker", "Git");
	}

	@Test
	void preferredLocationsAndCitySpellingsMatch() {
		var candidate = new CandidateFacts(2026, "B.Tech", "Computer Science", "ENTRY", "Pune",
				List.of("Software Engineer"), List.of(), List.of(), List.of("Java"), List.of(), true, 12, Map.of(), "JUNIOR",
				List.of("Bengaluru", "Hyderabad"));
		var onsite = new JobRequirements("Software Engineer", "Bangalore, Karnataka", "ONSITE", "FULL_TIME", null, null,
				null, List.of(skill("Java", Importance.REQUIRED)), "");

		var result = matching.evaluate(onsite, candidate);

		assertThat(result.preferenceChecks()).filteredOn(p -> p.preference().equals("location"))
				.extracting(MatchAssessment.Preference::result).containsExactly("MATCH");
	}

	@Test
	void eligibilityUsesYearsFromTheResumeWhenKnown() {
		assertThat(experienceCheck(3, 40)).isEqualTo("PASS");
		assertThat(experienceCheck(3, 30)).isEqualTo("UNKNOWN");
		assertThat(experienceCheck(3, 12)).isEqualTo("FAIL");
	}

	@Test
	void labelsFollowTheConfiguredThresholds() {
		var labels = MatchLabels.defaults();

		assertThat(labels.label(75, false)).isEqualTo("STRONG");
		assertThat(labels.label(74, false)).isEqualTo("GOOD");
		assertThat(labels.label(55, false)).isEqualTo("GOOD");
		assertThat(labels.label(35, false)).isEqualTo("FAIR");
		assertThat(labels.label(34, false)).isNull();
		assertThat(labels.label(90, true)).isNull();
		assertThat(labels.label(null, false)).isNull();
		assertThat(new MatchLabels(90, 60, 30).label(80, false)).isEqualTo("GOOD");
		assertThatThrownBy(() -> new MatchLabels(50, 60, 30)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void theSettingsFingerprintChangesWithWeightsAndLabels() {
		var other = new MatchService(new MatchWeights(35, 20, 10, 25, 7, 3), new MatchLabels(80, 55, 35));

		assertThat(other.settingsFingerprint()).isNotEqualTo(matching.settingsFingerprint());
		assertThat(new MatchService(MatchWeights.defaults()).settingsFingerprint()).isEqualTo(matching.settingsFingerprint());
	}

	private String experienceCheck(int years, int months) {
		var result = matching.evaluate(job("Software Engineer", exp(years, null), skills("Java")),
				candidate(List.of("Software Engineer"), months, "Java"));
		return result.eligibilityChecks().stream().filter(c -> c.rule().equals("experience")).findFirst().orElseThrow()
				.result();
	}

	private MatchAssessment.ExperienceSignal experience(int min, Integer max, int months) {
		return matching.evaluate(job("Software Engineer", exp(min, max), skills("Java")),
				candidate(List.of("Software Engineer"), months, "Java")).signals().experience();
	}

	private static JobRequirements.Experience exp(int min, Integer max) {
		return new JobRequirements.Experience(min, max, true, min + " years");
	}

	private static JobRequirements job(String title, JobRequirements.Experience experience, List<JobRequirements.Skill> skills) {
		return new JobRequirements(title, null, "UNKNOWN", "UNKNOWN", experience, null, null, skills, "");
	}

	private static List<JobRequirements.Skill> skills(String... names) {
		return java.util.Arrays.stream(names).map(name -> skill(name, Importance.REQUIRED)).toList();
	}

	private static JobRequirements.Skill skill(String name, Importance importance) {
		return new JobRequirements.Skill(name, importance, name);
	}

	private static CandidateFacts candidate(List<String> targets, Integer months, String... skills) {
		return new CandidateFacts(2026, "B.Tech", "Computer Science", null, null, targets, List.of(), List.of(),
				List.of(skills), List.of(), true, months, Map.of(), null, List.of());
	}

	private static int component(MatchAssessment result, String name) {
		return result.scoreBreakdown().stream().filter(c -> c.name().equals(name)).findFirst().orElseThrow().percent();
	}
}
