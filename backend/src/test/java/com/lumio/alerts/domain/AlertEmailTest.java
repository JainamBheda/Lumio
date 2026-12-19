package com.lumio.alerts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.lumio.alerts.domain.AlertEmail.Listing;
import com.lumio.alerts.domain.AlertSchedule.Frequency;

class AlertEmailTest {

	private static final String APP = "https://app.example";
	private static final String TOKEN = "ja1.token";
	private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

	private static Listing listing(String title, String company, String credit, String sourceUrl) {
		return new Listing(ID, title, company, "Pune", "ONSITE", "FULL_TIME", Instant.parse("2026-12-17T20:00:00Z"), true,
				List.of("Java", "SQL"), List.of("Kafka"), credit, sourceUrl);
	}

	@Test
	void bothPartsSayWhatTheJobIsWhyItFitsAndHowToStop() {
		AlertEmail email = AlertEmail.of(APP, TOKEN, Frequency.DAILY,
				List.of(listing("Java Developer", "Acme", null, "https://boards.example/1")), 3);

		assertThat(email.subject()).isEqualTo("4 new jobs match your profile");
		assertThat(email.text()).isEqualTo("""
				New jobs that match your profile, best match first.

				Java Developer at Acme
				Pune · On-site · Full-time · Posted 18 Dec
				Strong match. You have Java, SQL. It also asks for Kafka.
				https://app.example/jobs/00000000-0000-0000-0000-000000000001

				3 more new matches are on Pentalamp: https://app.example/jobs

				Read the listing on the employer's page before you apply. Real employers don't ask you to pay for a job.

				--\s
				You get this email because you turned on daily job alerts in Pentalamp. It has no tracking pixels or tracked links.
				Change how often: https://app.example/settings#job-alerts
				Stop these emails: https://app.example/job-alerts/stop?t=ja1.token
				""");
		assertThat(email.html()).contains("href=\"https://app.example/jobs/" + ID + "\"", "Java Developer", "Acme",
				"Pune · On-site · Full-time · Posted 18 Dec", "Strong match. You have Java, SQL. It also asks for Kafka.",
				"3 more new matches are on Pentalamp", "https://app.example/job-alerts/stop?t=ja1.token")
				.doesNotContain("<img", "<script", "%s", "boards.example");
	}

	@Test
	void jobFeedsAreCreditedWithALinkToTheirListing() {
		AlertEmail email = AlertEmail.of(APP, TOKEN, Frequency.WEEKLY,
				List.of(listing("Java Developer", "Acme", "via Jobicy", "https://jobicy.example/1?a=1&b=2")), 0);

		assertThat(email.text()).contains("via Jobicy: https://jobicy.example/1?a=1&b=2", "weekly job alerts");
		assertThat(email.html()).contains("<a href=\"https://jobicy.example/1?a=1&amp;b=2\" style=\"color:#555555\">via Jobicy</a>");
		assertThat(AlertEmail.of(APP, TOKEN, Frequency.WEEKLY,
				List.of(listing("Java Developer", "Acme", "via Jobicy", "javascript:alert(1)")), 0).html()).doesNotContain("javascript");
	}

	@Test
	void textFromListingsCannotAddMarkupOrLines() {
		AlertEmail email = AlertEmail.of(APP, TOKEN, Frequency.DAILY,
				List.of(listing("<b>Dev</b>\r\nBcc: x@example.com\u202E", "A & \"B\"", null, null)), 0);

		assertThat(email.subject()).isEqualTo("New match: <b>Dev</b> Bcc: x@example.com at A & \"B\"");
		assertThat(email.text()).contains("\n<b>Dev</b> Bcc: x@example.com at A & \"B\"\n").doesNotContain("\r", "\u202E");
		assertThat(email.html()).contains("&lt;b&gt;Dev&lt;/b&gt; Bcc: x@example.com", "A &amp; &quot;B&quot;").doesNotContain("<b>");

		String subject = AlertEmail.of(APP, TOKEN, Frequency.DAILY, List.of(listing("x".repeat(300), "Acme", null, null)), 0).subject();
		assertThat(subject).hasSize(120).endsWith("…");
	}

	@Test
	void whatAListingDoesntSayIsLeftOut() {
		Listing bare = new Listing(ID, "Analyst", "Acme", null, "UNKNOWN", "UNKNOWN", null, false, List.of(), List.of(), null, null);
		assertThat(AlertEmail.of(APP, TOKEN, Frequency.DAILY, List.of(bare), 1).text())
				.contains("Analyst at Acme\nGood match.\nhttps://app.example/jobs/", "1 more new match is on Pentalamp")
				.doesNotContain("null", "UNKNOWN", "Posted");
		Listing many = new Listing(ID, "Analyst", "Acme", "Pune", null, null, null, false,
				List.of("a", "b", "c", "d", "e", "f"), List.of(), null, null);
		assertThat(AlertEmail.of(APP, TOKEN, Frequency.DAILY, List.of(many), 0).text()).contains("You have a, b, c, d, e and more.");
	}
}
