package com.lumio.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.lumio.jobs.domain.AtsLinks.Board;

/** Job board links as careers pages write them. */
class AtsLinksTest {

	@Test
	void findsEachPlatformInLinksEmbedsAndApiCalls() {
		String html = """
				<a href="https://boards.greenhouse.io/acme/jobs/123">Engineer</a>
				<script src="https://boards.greenhouse.io/embed/job_board/js?for=acmeembed"></script>
				<iframe src="https://job-boards.eu.greenhouse.io/acmeeu"></iframe>
				fetch("https://boards-api.greenhouse.io/v1/boards/acmeapi/jobs")
				<a href="https://jobs.lever.co/leverco/abc-123">Apply</a>
				<a href="https://jobs.ashbyhq.com/Ashby%20Co/xyz">Role</a>
				fetch("https://api.ashbyhq.com/posting-api/job-board/ashbyapi")
				""";

		assertThat(AtsLinks.find(html)).containsExactly(
				new Board(JobSourceType.GREENHOUSE, "acmeembed"),
				new Board(JobSourceType.GREENHOUSE, "acmeapi"),
				new Board(JobSourceType.GREENHOUSE, "acme"),
				new Board(JobSourceType.GREENHOUSE, "acmeeu"),
				new Board(JobSourceType.LEVER, "leverco"),
				new Board(JobSourceType.ASHBY, "ashbyapi"),
				new Board(JobSourceType.ASHBY, "Ashby Co"));
	}

	@Test
	void repeatsAndPlatformPagesThatAreNotBoardsAreIgnored() {
		String html = """
				https://jobs.lever.co/acme https://jobs.lever.co/acme/1 https://jobs.eu.lever.co/euonly
				https://boards.greenhouse.io/embed/job_app?token=1 https://example.com/careers
				""";

		assertThat(AtsLinks.find(html)).containsExactly(new Board(JobSourceType.LEVER, "acme"));
		assertThat(AtsLinks.find(null)).isEmpty();
	}
}
