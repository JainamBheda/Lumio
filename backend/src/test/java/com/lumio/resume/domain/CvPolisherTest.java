package com.lumio.resume.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.lumio.resume.domain.CvPolisher.Suggestion;
import com.lumio.resume.domain.ResumeExtractionSchema.EducationReview;
import com.lumio.resume.domain.ResumeExtractionSchema.ExperienceReview;
import com.lumio.resume.domain.ResumeExtractionSchema.IdentityReview;
import com.lumio.resume.domain.ResumeExtractionSchema.ProjectReview;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeReviewData;

class CvPolisherTest {

	@Test
	void tidiesWordingAndSaysWhy() {
		assertThat(fix("Responsible for developing payment APIs")).isEqualTo("Developed payment APIs");
		assertThat(fix("I built a REST API")).isEqualTo("Built a REST API");
		assertThat(fix("successfully deployed the site")).isEqualTo("Deployed the site");
		assertThat(fix("Utilised Redis in order to cut load")).isEqualTo("Used Redis to cut load");
		assertThat(fix("built  a page in javascript and nodejs")).isEqualTo("Built a page in JavaScript and Node.js");
		assertThat(suggest("built  a page").getFirst().reasons()).containsExactly("Removes extra spaces", "Starts with a capital letter");
	}

	@Test
	void leavesAloneWhatItCannotBeSureOf() {
		for (String text : List.of("Built a REST API in Java", "Responsible for testing and deploying the site",
				"Responsible for a team of four", "We built a REST API", "I like testing", "npm package with 200 downloads",
				"Code at github.com/asha/javascript-tools", "Helped deploy the site", "Wrote node.js.map tooling")) {
			assertThat(suggest(text)).as(text).isEmpty();
		}
	}

	@Test
	void neverAddsANumberOrASkill() {
		String after = fix("Responsible for building dashboards in react and Mysql in order to report sales");
		assertThat(after).isEqualTo("Built dashboards in react and MySQL to report sales").doesNotContainPattern("\\d");
	}

	@Test
	void theSmallerGroupOfPointsFollowsTheLargerAtTheEnd() {
		var found = CvPolisher.suggest(experience(List.of("Built one.", "Built two.", "Built three")));
		assertThat(found).extracting(Suggestion::after).containsExactly("Built three.");
		found = CvPolisher.suggest(experience(List.of("Built one", "Built two", "Built three.", "Worked with Acme Pvt.")));
		assertThat(found).extracting(Suggestion::after).containsExactly("Built three");
	}

	@Test
	void repeatsAreOfferedForRemovalWithTheirPlace() {
		var data = new ResumeReviewData(null, null, null, null, List.of("Java", "Javascript", "ReactJS", "React", "C", "C++", "Own Tool"), null, null);
		assertThat(CvPolisher.suggest(data)).containsExactly(
				new Suggestion("skills", 1, null, null, "Javascript", "JavaScript", List.of("Writes technology names the usual way")),
				new Suggestion("skills", 3, null, null, "React", "", List.of("Removes a repeated skill")));
		assertThat(CvPolisher.suggest(experience(List.of("Built one", "built one")))).containsExactly(
				new Suggestion("experience", 0, "responsibilities", 1, "built one", "", List.of("Removes a repeated point")));
	}

	@Test
	void datesAreOnlyTouchedWhenTheyAreMixed() {
		assertThat(CvPolisher.suggest(dated("2024-06", "2025-01"))).isEmpty();
		assertThat(CvPolisher.suggest(dated("June 2024", "Present"))).isEmpty();
		assertThat(CvPolisher.suggest(dated("2024-06", "January 2025"))).extracting(Suggestion::after).containsExactly("Jun 2024", "Jan 2025");
		assertThat(CvPolisher.suggest(dated("Summer 2024", "2025-01"))).isEmpty();
	}

	@Test
	void emptyDetailsGiveNoSuggestions() {
		assertThat(CvPolisher.suggest(new ResumeReviewData(null, null, null, null, null, null, null))).isEmpty();
		var blank = new ResumeReviewData(new IdentityReview(null, null, null, null, null, null, null, null, null, " "),
				java.util.Arrays.asList((EducationReview) null), java.util.Arrays.asList(null, new ExperienceReview(null, null, null, null, null, null, null, null, null)),
				java.util.Arrays.asList(null, new ProjectReview(null, null, null, null, null, null, null)), java.util.Arrays.asList(null, " "), null, null);
		assertThat(CvPolisher.suggest(blank)).isEmpty();
	}

	private static List<Suggestion> suggest(String point) {
		return CvPolisher.suggest(experience(List.of(point)));
	}

	private static String fix(String point) {
		return suggest(point).getFirst().after();
	}

	private static ResumeReviewData experience(List<String> points) {
		return new ResumeReviewData(null, null, List.of(new ExperienceReview("Acme", "Developer", null, null, null, null, points, null, null)),
				null, null, null, null);
	}

	private static ResumeReviewData dated(String start, String end) {
		return new ResumeReviewData(null, null, List.of(new ExperienceReview("Acme", "Developer", null, null, start, end, null, null, null)),
				null, null, null, null);
	}
}
