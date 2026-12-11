package com.lumio.gmail.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GmailGrantTest {

	private static final String SEND = GmailGrant.SEND_SCOPE;
	private static final Instant NOW = Instant.parse("2026-12-07T10:00:00Z");

	@Test
	void asksOnlyForIdentityAndSend() {
		assertThat(GmailGrant.REQUESTED.split(" ")).containsExactly("openid", "email", SEND);
		assertThat(GmailGrant.REQUESTED).doesNotContain("readonly", "modify", "compose", "mail.google.com", "metadata");
	}

	@Test
	void acceptsSendWithIdentityScopesOnly() {
		assertThat(GmailGrant.check("openid " + SEND + " https://www.googleapis.com/auth/userinfo.email"))
				.isEqualTo(GmailGrant.Verdict.OK);
		assertThat(GmailGrant.check(SEND + " openid email profile https://www.googleapis.com/auth/userinfo.profile"))
				.isEqualTo(GmailGrant.Verdict.OK);
	}

	@Test
	void refusesAGrantWithoutSendOrWithAnyOtherScope() {
		assertThat(GmailGrant.check("openid email")).isEqualTo(GmailGrant.Verdict.MISSING_SEND);
		assertThat(GmailGrant.check("")).isEqualTo(GmailGrant.Verdict.MISSING_SEND);
		assertThat(GmailGrant.check(null)).isEqualTo(GmailGrant.Verdict.MISSING_SEND);
		assertThat(GmailGrant.check(SEND + " https://www.googleapis.com/auth/gmail.readonly"))
				.isEqualTo(GmailGrant.Verdict.EXTRA_SCOPES);
		assertThat(GmailGrant.check(SEND + " https://mail.google.com/")).isEqualTo(GmailGrant.Verdict.EXTRA_SCOPES);
		assertThat(GmailGrant.check("openid https://www.googleapis.com/auth/drive.file"))
				.isEqualTo(GmailGrant.Verdict.EXTRA_SCOPES);
		assertThat(GmailGrant.normalized(" " + SEND + "  openid openid ")).isEqualTo(SEND + " openid");
	}

	@Test
	void readsTheVerifiedAddressFromAnIdTokenForThisClientOnly() {
		assertThat(GmailGrant.address(claims("https://accounts.google.com", "\"client\"", 600, "true", "Asha.Rao@Gmail.com"),
				"client", NOW)).contains("asha.rao@gmail.com");
		assertThat(GmailGrant.address(claims("accounts.google.com", "[\"other\",\"client\"]", 600, "true", "a@b.example"),
				"client", NOW)).contains("a@b.example");

		assertThat(GmailGrant.address(claims("https://evil.example", "\"client\"", 600, "true", "a@b.example"), "client", NOW))
				.isEmpty();
		assertThat(GmailGrant.address(claims("https://accounts.google.com", "\"other\"", 600, "true", "a@b.example"),
				"client", NOW)).isEmpty();
		assertThat(GmailGrant.address(claims("https://accounts.google.com", "\"client\"", -1, "true", "a@b.example"),
				"client", NOW)).isEmpty();
		assertThat(GmailGrant.address(claims("https://accounts.google.com", "\"client\"", 600, "false", "a@b.example"),
				"client", NOW)).isEmpty();
		assertThat(GmailGrant.address(claims("https://accounts.google.com", "\"client\"", 600, "true", ""), "client", NOW))
				.isEmpty();
		assertThat(GmailGrant.address(null, "client", NOW)).isEmpty();
	}

	@Test
	void pkceChallengeIsTheS256OfTheVerifier() {
		// RFC 7636 appendix B.
		assertThat(GmailGrant.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
				.isEqualTo("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
		assertThat(GmailGrant.random()).hasSize(43).isNotEqualTo(GmailGrant.random());
	}

	private static JsonNode claims(String iss, String aud, long expiresIn, String verified, String email) {
		return new JsonMapper().readTree("{\"iss\":\"" + iss + "\",\"aud\":" + aud + ",\"exp\":"
				+ (NOW.getEpochSecond() + expiresIn) + ",\"email_verified\":" + verified + ",\"email\":\"" + email + "\"}");
	}
}
