package com.lumio.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AtsJobLinkTest {

	private static final String LEVER = "https://jobs.lever.co/acme/29f8892c-e0fe-4bb0-a1c1-5c19be4698e9";

	@ParameterizedTest
	@ValueSource(strings = {LEVER, LEVER + "/apply?lever-source=LinkedIn", LEVER + "/thanks", LEVER + "/",
			"https://jobs.lever.co/ACME/29F8892C-E0FE-4BB0-A1C1-5C19BE4698E9/apply"})
	void everyPageOfALeverJobIsTheSameJob(String address) {
		var link = AtsJobLink.parse(address).orElseThrow();
		assertThat(link.sameJob(AtsJobLink.parse(LEVER).orElseThrow())).isTrue();
		assertThat(link.provider()).isEqualTo(JobSourceType.LEVER);
		assertThat(link.page()).isEqualToIgnoringCase(LEVER);
	}

	@Test
	void readsGreenhouseListingsConfirmationsAndEmbeddedForms() {
		var listing = AtsJobLink.parse("https://job-boards.greenhouse.io/acme/jobs/497?gh_src=1").orElseThrow();
		assertThat(listing).isEqualTo(new AtsJobLink(JobSourceType.GREENHOUSE, "acme", "497",
				"https://job-boards.greenhouse.io/acme/jobs/497"));
		assertThat(AtsJobLink.parse("https://boards.greenhouse.io/acme/jobs/497/confirmation")).contains(listing);
		assertThat(AtsJobLink.parse("https://boards.greenhouse.io/embed/job_app?for=acme&token=497&b=x")).contains(listing);
		assertThat(AtsJobLink.parse("https://job-boards.eu.greenhouse.io/acme/jobs/497").orElseThrow().page())
				.isEqualTo("https://job-boards.eu.greenhouse.io/acme/jobs/497");
	}

	@Test
	void readsAshbyBoardsWhateverTheirCaseOrSpaces() {
		var link = AtsJobLink.parse("https://jobs.ashbyhq.com/My%20Co/2bccaba8-4b24-48c1-8c4a-cd97854a5dcd/application").orElseThrow();
		assertThat(link.boardId()).isEqualTo("My Co");
		assertThat(link.page()).isEqualTo("https://jobs.ashbyhq.com/My%20Co/2bccaba8-4b24-48c1-8c4a-cd97854a5dcd");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "not a url", "http://jobs.lever.co/acme/29f8892c-e0fe-4bb0-a1c1-5c19be4698e9",
			"https://jobs.lever.co/acme", "https://jobs.lever.co.evil.example/acme/29f8892c-e0fe-4bb0-a1c1-5c19be4698e9",
			"https://user@jobs.lever.co/acme/29f8892c-e0fe-4bb0-a1c1-5c19be4698e9", "https://www.linkedin.com/jobs/view/1",
			"https://boards.greenhouse.io/embed/job_app?for=acme", "https://boards.greenhouse.io/embed/job_app?for=../x&token=1",
			"https://job-boards.greenhouse.io/acme/jobs/abc"})
	void everythingElseIsNotAJob(String address) {
		assertThat(AtsJobLink.parse(address)).isEmpty();
	}

	@Test
	void twoJobsOnOneBoardDiffer() {
		var one = AtsJobLink.parse("https://job-boards.greenhouse.io/acme/jobs/497").orElseThrow();
		assertThat(one.sameJob(AtsJobLink.parse("https://job-boards.greenhouse.io/acme/jobs/498").orElseThrow())).isFalse();
		assertThat(one.sameJob(AtsJobLink.parse("https://job-boards.greenhouse.io/beta/jobs/497").orElseThrow())).isFalse();
		assertThat(AtsJobLink.parse(null)).isEmpty();
	}
}
