package com.lumio.common.logging;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PiiRedactorTest {

	@Test
	void redactsEmailAndIndianMobileNumber() {
		String redacted = PiiRedactor.redact("Student aarav.sharma@example.com called +91 98765 43210.");

		assertThat(redacted).contains("[REDACTED]");
		assertThat(redacted).doesNotContain("aarav.sharma@example.com");
		assertThat(redacted).doesNotContain("98765");
	}

	@Test
	void redactsSecretsAndTokens() {
		String redacted = PiiRedactor.redact("password=hunter2 token: abc123 "
				+ "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.signature");

		assertThat(redacted).doesNotContain("hunter2");
		assertThat(redacted).doesNotContain("abc123");
		assertThat(redacted).doesNotContain("eyJhbGciOi");
		assertThat(redacted).contains("password=[REDACTED]");
	}

	@Test
	void redactsResumeContentIncludingSpaces() {
		String redacted = PiiRedactor.redact("resumeText=Experienced Java developer from Pune");

		assertThat(redacted).isEqualTo("resumeText=[REDACTED]");
	}

	@Test
	void redactsMapValuesWithoutMutatingSource() {
		Map<String, String> source = Map.of("note", "Email me at aarav@example.com");

		Map<String, String> redacted = PiiRedactor.redact(source);

		assertThat(redacted.get("note")).isEqualTo("Email me at [REDACTED]");
		assertThat(source.get("note")).contains("aarav@example.com");
	}

	@Test
	void redactsSpelledOutAddresses() {
		assertThat(PiiRedactor.redact("Mail careers [at] acme [dot] co [dot] in today"))
				.isEqualTo("Mail [REDACTED] today");
		assertThat(PiiRedactor.redact("Write to asha.rao (at) acme.com")).isEqualTo("Write to [REDACTED]");
		assertThat(PiiRedactor.redact("Write to jobs{at}acme{dot}io")).isEqualTo("Write to [REDACTED]");
		assertThat(PiiRedactor.redact("CV to hr AT acme DOT com")).isEqualTo("CV to [REDACTED]");
		// Ordinary prose is left alone.
		assertThat(PiiRedactor.redact("Look at the dot plot at noon")).isEqualTo("Look at the dot plot at noon");
	}

	@Test
	void redactsSavedApplicationAnswers() {
		assertThat(PiiRedactor.redact("Call +1 415-555-0100 today")).isEqualTo("Call [REDACTED] today");
		assertThat(PiiRedactor.redact("Call +44 (20) 7946 0958 today")).isEqualTo("Call [REDACTED] today");
		assertThat(PiiRedactor.redact("expectedPay=8 LPA; noticePeriod=30 days, stage=APPLIED"))
				.isEqualTo("expectedPay=[REDACTED]; noticePeriod=[REDACTED], stage=APPLIED");
		// Sums and time zones are left alone.
		assertThat(PiiRedactor.redact("score +12 at 10:00 +05:30")).isEqualTo("score +12 at 10:00 +05:30");
	}

	@Test
	void redactsExtensionKeys() {
		assertThat(PiiRedactor.redact("refused plx_" + "Ab3_-".repeat(8) + "xyz today")).isEqualTo("refused [REDACTED] today");
	}

	@Test
	void redactsLinksThatStopJobAlerts() {
		assertThat(PiiRedactor.redact("POST /one-click?t=ja1." + "aB3_-c".repeat(7) + "Z 200"))
				.isEqualTo("POST /one-click?t=[REDACTED] 200");
	}

	@Test
	void redactsOptOutTokens() {
		String token = "o1." + "A".repeat(43) + "." + "b_-".repeat(14) + "c";
		String redacted = PiiRedactor.redact("GET /opt-out?t=" + token + " 200");

		assertThat(redacted).isEqualTo("GET /opt-out?t=[REDACTED] 200");
	}

	@Test
	void redactsGoogleOAuthCredentialsAndSealedTokens() {
		String access = "ya29.a0AfB_byC" + "x".repeat(40);
		String refresh = "1//0gLx" + "Y".repeat(40);
		String code = "4/0AeaYSH" + "z".repeat(30);
		String sealed = "gt1.0123456789ab." + "Q".repeat(60);

		assertThat(PiiRedactor.redact("got " + access + " and " + refresh)).isEqualTo("got [REDACTED] and [REDACTED]");
		assertThat(PiiRedactor.redact("GET /api/v1/gmail/callback?code=" + code + "&state=x"))
				.isEqualTo("GET /api/v1/gmail/callback?code=[REDACTED]&state=x");
		assertThat(PiiRedactor.redact("row " + sealed)).isEqualTo("row [REDACTED]");
		// Ordinary text that merely looks similar stays.
		assertThat(PiiRedactor.redact("Rated 4/5 by 1/2 of users, see /docs/4/intro"))
				.isEqualTo("Rated 4/5 by 1/2 of users, see /docs/4/intro");
	}

	@Test
	void redactsLinkedInCredentials() {
		String secret = "WPL_AP1.AbCdEf0123456789.x+Y/z==";
		String code = "AQ" + "Tx_9-".repeat(20);

		assertThat(PiiRedactor.redact("configured " + secret)).isEqualTo("configured [REDACTED]");
		assertThat(PiiRedactor.redact("GET /login/oauth2/code/linkedin?code=" + code + "&state=x"))
				.isEqualTo("GET /login/oauth2/code/linkedin?code=[REDACTED]&state=x");
		// Ordinary text that merely starts alike stays.
		assertThat(PiiRedactor.redact("AQI readings for AQUA Labs")).isEqualTo("AQI readings for AQUA Labs");
	}

	@Test
	void redactsJobFeedKeysInAddresses() {
		assertThat(PiiRedactor.redact("GET https://api.adzuna.com/v1/api/jobs/in/search/1?app_id=a1b2c3&app_key=0123abcdef&what=java"))
				.isEqualTo("GET https://api.adzuna.com/v1/api/jobs/in/search/1?app_id=[REDACTED]&app_key=[REDACTED]&what=java");
		assertThat(PiiRedactor.redact("POST https://jooble.org/api/1a2b3c4d-5e6f-7a8b-9c0d-0123456789ab failed"))
				.isEqualTo("POST https://jooble.org/api/[REDACTED] failed");
		// Other APIs' paths stay readable.
		assertThat(PiiRedactor.redact("GET https://example.com/api/v1/jobs")).isEqualTo("GET https://example.com/api/v1/jobs");
	}

	@Test
	void neutralizesControlCharacters() {
		assertThat(PiiRedactor.redact("line one\nline two\r")).isEqualTo("line one line two ");
	}

	@Test
	void handlesNullValues() {
		assertThat(PiiRedactor.redact((String) null)).isNull();
		assertThat(PiiRedactor.redact((Map<String, String>) null)).isEmpty();
	}

}
