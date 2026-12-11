package com.lumio.outreach.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ListingReaderTest {

	@Test
	void quotesTheFirstSentenceAboutTheEmployer() {
		String description = """
				About the role
				You will build APIs for our payments platform.
				Northwind Labs builds routing software used by delivery fleets in 40 cities. Apply below.
				We are an equal opportunity employer and value diversity at our company.
				""";

		assertThat(ListingReader.observation("Northwind Labs", description))
				.isEqualTo("Northwind Labs builds routing software used by delivery fleets in 40 cities.");
	}

	@Test
	void acceptsWeAndOurSentencesAndBulletPoints() {
		assertThat(ListingReader.observation("Acme", "- We're a twelve-person team rebuilding how clinics book appointments"))
				.isEqualTo("We're a twelve-person team rebuilding how clinics book appointments.");
		assertThat(ListingReader.observation("Acme", "Our team ships the data pipeline behind every product report."))
				.isEqualTo("Our team ships the data pipeline behind every product report.");
	}

	@Test
	void skipsBoilerplateLinksAddressesAndQuestions() {
		assertThat(ListingReader.observation("Acme", """
				We are an equal opportunity employer and do not discriminate on any basis.
				We offer competitive salary and benefits to everyone who joins.
				We read every application sent to careers@acme.example within a week.
				Our story is at https://acme.example/about for anyone who is curious.
				Are we the right team for someone who loves hard problems?
				""")).isNull();
		assertThat(ListingReader.observation("Acme", null)).isNull();
		assertThat(ListingReader.observation("Acme", "We build.")).isNull();
	}
}
