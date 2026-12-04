package com.lumio.matching;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.matching.JobRequirements;
import com.lumio.common.matching.MatchAssessment;
import com.lumio.common.matching.MatchWeights;
import com.lumio.jobs.analysis.JobDescriptionAnalysisService;
import com.lumio.matching.api.MatchService;

/** Matching behaviour on listing text, from extraction through to the verdict. */
class MatchServiceTest {

	private final JobDescriptionAnalysisService analysis = new JobDescriptionAnalysisService();
	private final MatchService matching = new MatchService(MatchWeights.defaults());

	@Test
	void companyAgeDoesNotDisqualifyAFresher() {
		var result = match("Marketing Associate",
				"We started 12 years ago. Join our internal team in good company. Freshers welcome.", fresher());

		assertThat(check(result, "experience").result()).isEqualTo("PASS");
		assertThat(result.eligibility()).isEqualTo("ELIGIBLE");
	}

	@Test
	void missingSkillsAreTheJobsSkillsTheCandidateLacks() {
		var result = match("Java Developer", "We need Java and Kubernetes.",
				fresher("Java", "Figma", "C"));

		assertThat(result.matchedSkills()).containsExactly("Java");
		assertThat(result.missingSkills()).containsExactly("Kubernetes");
	}

	@Test
	void addingUnrelatedSkillsNeverLowersTheScore() {
		String listing = "Requirements: Java and SQL.";
		Integer focused = match("Developer", listing, fresher("Java")).score();
		Integer broad = match("Developer", listing, fresher("Java", "Figma", "Excel", "Docker")).score();

		assertThat(broad).isEqualTo(focused);
	}

	@Test
	void preferencesNeverMakeACandidateIneligible() {
		var candidate = new CandidateFacts(2026, "B.Tech", "Computer Science", "ENTRY", "Pune",
				List.of("Software Engineer"), List.of("INTERNSHIP"), List.of("REMOTE"), List.of("Java"), List.of(), false);
		var requirements = requirements("Software Engineer", "Freshers welcome. Java required.", "Mumbai", "ONSITE",
				"FULL_TIME");

		var result = matching.evaluate(requirements, candidate);

		assertThat(result.eligibility()).isEqualTo("ELIGIBLE");
		assertThat(result.preferenceChecks()).extracting(MatchAssessment.Preference::result)
				.containsExactly("MISMATCH", "MISMATCH", "MISMATCH");
		assertThat(result.score()).isPositive();
	}

	@Test
	void ineligibleListingsKeepTheirScoreAndExplainTheFailure() {
		var result = match("Java Engineer", "Requires at least 5 years of experience with Java.", fresher("Java"));

		assertThat(result.eligibility()).isEqualTo("NOT_ELIGIBLE");
		assertThat(result.explanation()).contains("5 years");
		assertThat(result.score()).isNotNull();
	}

	@Test
	void experienceBoundariesDistinguishPassUnknownAndFail() {
		assertThat(experienceResult("Minimum 0-2 years of experience.", "ENTRY")).isEqualTo("PASS");
		assertThat(experienceResult("Minimum 1 year of experience.", "ENTRY")).isEqualTo("UNKNOWN");
		assertThat(experienceResult("Minimum 2 years of experience.", "ENTRY")).isEqualTo("FAIL");
		assertThat(experienceResult("Minimum 3 years of experience.", "EARLY_CAREER")).isEqualTo("UNKNOWN");
		assertThat(experienceResult("Minimum 4 years of experience.", "EARLY_CAREER")).isEqualTo("FAIL");
		assertThat(experienceResult("Minimum 4 years of experience.", null)).isEqualTo("UNKNOWN");
		assertThat(experienceResult("5 years of experience preferred.", "ENTRY")).isEqualTo("UNKNOWN");
	}

	@Test
	void graduationYearRulesHandleListsRangesAndOnwards() {
		assertThat(graduationResult("Open to the 2025 and 2026 batches.", 2026)).isEqualTo("PASS");
		assertThat(graduationResult("Graduating in 2024-2025.", 2026)).isEqualTo("FAIL");
		assertThat(graduationResult("2024 passouts onwards may apply.", 2027)).isEqualTo("PASS");
		assertThat(graduationResult("Open to the 2026 batch.", null)).isEqualTo("UNKNOWN");
	}

	@Test
	void degreeLevelFailsOnlyWhenRequiredWithoutAnAlternative() {
		assertThat(educationResult("A Master's degree is required.", "B.Tech")).isEqualTo("FAIL");
		assertThat(educationResult("A Master's degree or equivalent experience is required.", "B.Tech")).isEqualTo("UNKNOWN");
		assertThat(educationResult("B.E./B.Tech in Computer Science required.", "B.Tech")).isEqualTo("PASS");
		assertThat(educationResult("A Master's degree is preferred.", "B.Tech")).isEqualTo("UNKNOWN");
		assertThat(educationResult("You will be a great teammate.", "B.Tech")).isEqualTo("UNKNOWN");
	}

	@Test
	void commonDegreeSpellingsAreRead() {
		assertThat(educationResult("BE/B.Tech required.", "BE Computer Science")).isEqualTo("PASS");
		assertThat(educationResult("A Master's degree in Computer Science is required.", "B.Tech")).isEqualTo("FAIL");
		assertThat(educationResult("You must be a team player.", "B.Tech")).isEqualTo("UNKNOWN");
	}

	@Test
	void aSkillAbsentFromTheResumeIsUnknownRatherThanFailed() {
		var result = match("Developer", "Requirements: Java and Kubernetes.", fresher("Java"));

		assertThat(check(result, "required_skills").result()).isEqualTo("UNKNOWN");
		assertThat(check(result, "required_skills").reason()).contains("Kubernetes");
	}

	@Test
	void nothingStatedAndNothingKnownGivesNoVerdictAndNoScore() {
		var nobody = new CandidateFacts(null, null, null, null, null, List.of(), List.of(), List.of(), List.of(),
				List.of(), false);

		var result = match("Analyst", "Role details.", nobody);

		assertThat(result.eligibility()).isEqualTo("INSUFFICIENT_DATA");
		assertThat(result.score()).isNull();
		assertThat(result.missingData()).isNotEmpty();
	}

	@Test
	void theSameInputsAlwaysProduceTheSameAssessment() {
		String listing = "Requirements: Java and SQL. Nice to have: AWS.";

		assertThat(match("Developer", listing, fresher("Java", "AWS")))
				.isEqualTo(match("Developer", listing, fresher("Java", "AWS")));
	}

	private String experienceResult(String listing, String band) {
		var candidate = new CandidateFacts(null, null, null, band, null, List.of(), List.of(), List.of(), List.of(),
				List.of(), false);
		return check(match("Analyst", listing, candidate), "experience").result();
	}

	private String graduationResult(String listing, Integer year) {
		var candidate = new CandidateFacts(year, null, null, null, null, List.of(), List.of(), List.of(), List.of(),
				List.of(), false);
		return check(match("Analyst", listing, candidate), "graduation_year").result();
	}

	private String educationResult(String listing, String degree) {
		var candidate = new CandidateFacts(null, degree, "Computer Science", null, null, List.of(), List.of(), List.of(),
				List.of(), List.of(), false);
		return check(match("Analyst", listing, candidate), "education").result();
	}

	private static CandidateFacts fresher(String... skills) {
		return new CandidateFacts(2026, "B.Tech", "Computer Science", "ENTRY", null, List.of(), List.of(), List.of(),
				List.of(skills), List.of(), false);
	}

	private MatchAssessment match(String title, String description, CandidateFacts candidate) {
		return matching.evaluate(requirements(title, description, null, "UNKNOWN", "UNKNOWN"), candidate);
	}

	private JobRequirements requirements(String title, String description, String location, String workMode, String type) {
		return analysis.analyze(title, location, type, description).requirements(title, location, workMode, type, description);
	}

	private static MatchAssessment.Check check(MatchAssessment assessment, String rule) {
		return assessment.eligibilityChecks().stream().filter(c -> c.rule().equals(rule)).findFirst().orElseThrow();
	}
}
