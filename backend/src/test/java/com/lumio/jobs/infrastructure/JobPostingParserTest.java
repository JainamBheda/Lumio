package com.lumio.jobs.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.lumio.jobs.domain.IndiaLocations;
import com.lumio.jobs.domain.JobListing;

import tools.jackson.databind.json.JsonMapper;

/** schema.org JobPosting JSON-LD as careers pages publish it. Made-up postings. */
class JobPostingParserTest {

	private static final URI PAGE = URI.create("https://acme.example/careers/");
	private static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");
	private final JobPostingParser parser = new JobPostingParser(new JsonMapper());

	@Test
	void readsStatedFieldsOnly() {
		var listings = parser.parse(page("""
				{"@context":"https://schema.org","@type":"JobPosting","title":"Graduate Software Engineer",
				 "identifier":{"@type":"PropertyValue","name":"Acme","value":"SE-42"},
				 "description":"<p>Java and Spring Boot. 2026 graduates.</p>","datePosted":"2026-12-01",
				 "validThrough":"2027-01-31T23:59","employmentType":["FULL_TIME"],"url":"/careers/se-42",
				 "jobLocation":{"@type":"Place","address":{"@type":"PostalAddress","addressLocality":"Bengaluru",
				   "addressRegion":"KA","addressCountry":"IN"}},
				 "baseSalary":{"@type":"MonetaryAmount","currency":"INR",
				   "value":{"@type":"QuantitativeValue","minValue":800000,"maxValue":1200000,"unitText":"YEAR"}}}
				"""), PAGE, NOW);

		assertThat(listings).singleElement().satisfies(job -> {
			assertThat(job.externalId()).isEqualTo("id:SE-42");
			assertThat(job.title()).isEqualTo("Graduate Software Engineer");
			assertThat(job.location()).isEqualTo("Bengaluru, KA, India");
			assertThat(job.workMode()).isEqualTo("UNKNOWN");
			assertThat(job.employmentType()).isEqualTo("FULL_TIME");
			assertThat(job.applyUrl()).isEqualTo("https://acme.example/careers/se-42");
			assertThat(job.publishedAt()).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
			assertThat(job.compensation()).isEqualTo("INR 800,000–1,200,000 a year");
			assertThat(job.company()).isNull();
		});
	}

	@Test
	void readsGraphsAndListsAndSkipsExpiredAndBrokenBlocks() {
		String html = "<script type=\"application/ld+json\">{ not json </script>" + page("""
				{"@context":"https://schema.org","@graph":[
				  {"@type":"Organization","name":"Acme"},
				  {"@type":"JobPosting","title":"Data Intern","employmentType":"INTERN","jobLocationType":"TELECOMMUTE",
				   "applicantLocationRequirements":{"@type":"Country","name":"India"},"description":"Learn."},
				  {"@type":["JobPosting"],"title":"Old Role","validThrough":"2026-11-30"}]}
				""") + page("""
				[{"@type":"JobPosting","title":"QA Engineer","url":"https://acme.example/careers/qa"},
				 {"@type":"JobPosting","title":"QA Engineer","url":"https://acme.example/careers/qa"}]
				""");

		var listings = parser.parse(html, PAGE, NOW);

		assertThat(listings).extracting(JobListing::title).containsExactly("Data Intern", "QA Engineer");
		JobListing intern = listings.get(0);
		assertThat(intern.workMode()).isEqualTo("REMOTE");
		assertThat(intern.employmentType()).isEqualTo("INTERNSHIP");
		assertThat(intern.location()).isEqualTo("India");
		assertThat(IndiaLocations.openToIndia(intern.location(), intern.workMode())).isTrue();
		// No identifier and no own address: the content identifies it, so a resync finds the same id.
		assertThat(intern.externalId()).startsWith("hash:")
				.isEqualTo(parser.parse(html, PAGE, NOW).get(0).externalId());
		assertThat(listings.get(1).externalId()).isEqualTo("url:https://acme.example/careers/qa");
	}

	@Test
	void missingFieldsStayUnknownAndUnsafeLinksAreNotUsed() {
		var listings = parser.parse(page("""
				{"@type":"JobPosting","title":"Analyst","url":"javascript:alert(1)","baseSalary":{"currency":"USD"}}
				"""), PAGE, NOW);

		assertThat(listings).singleElement().satisfies(job -> {
			assertThat(job.location()).isEmpty();
			assertThat(job.employmentType()).isEqualTo("UNKNOWN");
			assertThat(job.publishedAt()).isNull();
			assertThat(job.compensation()).isNull();
			assertThat(job.applyUrl()).isEqualTo(PAGE.toString());
		});
		assertThat(parser.parse("<html>No data</html>", PAGE, NOW)).isEmpty();
	}

	@Test
	void jobLinksAreSameSiteJobPagesWithoutQueriesOrRepeats() {
		String html = """
				<a href="/careers/backend-engineer">Backend</a>
				<a href="/careers/backend-engineer?utm=x#apply">Backend again</a>
				<a href="https://acme.example/jobs/123/">Job 123</a>
				<a href="/careers/">Index</a>
				<a href="/about">About</a>
				<a href="https://other.example/jobs/9">Elsewhere</a>
				<a href="mailto:jobs@acme.example">Mail</a>
				""";

		assertThat(parser.jobLinks(html, PAGE)).containsExactly(
				URI.create("https://acme.example/careers/backend-engineer"),
				URI.create("https://acme.example/jobs/123/"));
	}

	private static String page(String jsonLd) {
		return "<html><head><script type=\"application/ld+json\">" + jsonLd + "</script></head></html>";
	}
}
