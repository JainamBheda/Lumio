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
	void findsTheIndianPlatformsAndLeavesTheirOwnPagesOut() {
		String html = """
				<a href="https://Acme.keka.com/careers/jobdetails/12">Keka</a>
				<a href="https://acme.keka.com/#/login">Staff sign-in</a>
				<a href="https://www.keka.com/careers">Keka itself</a>
				<a href="https://salesdemo.keka.com/careers">Made-up jobs</a>
				<a href="https://test1.zohorecruit.in/jobs/Careers">Made-up jobs</a>
				<a href="https://acmelabs.zohorecruit.in/jobs/Careers/123/Developer">Zoho</a>
				<a href="https://ab.fa.us2.oraclecloud.com/hcmUI/CandidateExperience/en/sites/CX/job/1">Oracle</a>
				<a href="https://jpx.fa.oraclecloud.com/hcmUI/CandidateExperience/en-GB/sites/CX_1001/jobs">Oracle</a>
				""";

		assertThat(AtsLinks.find(html)).containsExactly(
				new Board(JobSourceType.KEKA, "acme"),
				new Board(JobSourceType.ZOHO_RECRUIT, "acmelabs.zohorecruit.in"),
				new Board(JobSourceType.ORACLE, "ab.fa.us2.oraclecloud.com/CX"),
				new Board(JobSourceType.ORACLE, "jpx.fa.oraclecloud.com/CX_1001"));
		assertThat(AtsLinks.boardPage(JobSourceType.KEKA, "acme")).isEqualTo("https://acme.keka.com/careers");
		assertThat(AtsLinks.boardPage(JobSourceType.ORACLE, "ab.fa.us2.oraclecloud.com/CX"))
				.isEqualTo("https://ab.fa.us2.oraclecloud.com/hcmUI/CandidateExperience/en/sites/CX");
	}

	@Test
	void findsTheNewerPlatformsAndKeepsWorkdaySitesWithTheirCase() {
		String html = """
				<a href="https://jobs.smartrecruiters.com/AcmeCorp/744000-engineer">SR</a>
				fetch("https://api.smartrecruiters.com/v1/companies/AcmeApi/postings")
				<a href="https://apply.workable.com/acme-labs/j/AB12CD/">Workable</a>
				<script src="https://apply.workable.com/api/v1/widget/accounts/acmewidget"></script>
				<a href="https://Acme-NL.recruitee.com/o/designer">Recruitee</a>
				<a href="https://acmegmbh.jobs.personio.de/job/12">Personio</a>
				<a href="https://acme-uk.jobs.personio.com/">Personio .com</a>
				<a href="https://acme.wd3.myworkdayjobs.com/en-US/Careers/job/Pune/Engineer_R1">Workday</a>
				fetch("https://beta.wd5.myworkdayjobs.com/wday/cxs/beta/External/jobs")
				""";

		assertThat(AtsLinks.find(html)).containsExactly(
				new Board(JobSourceType.SMARTRECRUITERS, "AcmeApi"),
				new Board(JobSourceType.SMARTRECRUITERS, "AcmeCorp"),
				new Board(JobSourceType.WORKABLE, "acmewidget"),
				new Board(JobSourceType.WORKABLE, "acme-labs"),
				new Board(JobSourceType.RECRUITEE, "acme-nl"),
				new Board(JobSourceType.PERSONIO, "acmegmbh"),
				new Board(JobSourceType.PERSONIO, "acme-uk.jobs.personio.com"),
				new Board(JobSourceType.WORKDAY, "beta.wd5.myworkdayjobs.com/External"),
				new Board(JobSourceType.WORKDAY, "acme.wd3.myworkdayjobs.com/Careers"));
	}

	@Test
	void repeatsAndPlatformPagesThatAreNotBoardsAreIgnored() {
		String html = """
				https://jobs.lever.co/acme https://jobs.lever.co/acme/1 https://jobs.eu.lever.co/euonly
				https://boards.greenhouse.io/embed/job_app?token=1 https://example.com/careers
				https://www.recruitee.com/ https://apply.workable.com/j/AB12 https://acme.wd1.myworkdayjobs.com/en-US
				""";

		assertThat(AtsLinks.find(html)).containsExactly(new Board(JobSourceType.LEVER, "acme"));
		assertThat(AtsLinks.find(null)).isEmpty();
	}

	@Test
	void boardPagesPointAtEachPlatformsPublicPage() {
		assertThat(AtsLinks.boardPage(JobSourceType.RECRUITEE, "acme")).isEqualTo("https://acme.recruitee.com/");
		assertThat(AtsLinks.boardPage(JobSourceType.PERSONIO, "acme")).isEqualTo("https://acme.jobs.personio.de/");
		assertThat(AtsLinks.boardPage(JobSourceType.PERSONIO, "acme.jobs.personio.com")).isEqualTo("https://acme.jobs.personio.com/");
		assertThat(AtsLinks.boardPage(JobSourceType.WORKDAY, "acme.wd3.myworkdayjobs.com/Careers"))
				.isEqualTo("https://acme.wd3.myworkdayjobs.com/Careers");
		assertThat(AtsLinks.boardPage(JobSourceType.JOBICY, "all")).isNull();
	}
}
