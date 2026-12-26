package com.lumio.contacts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.lumio.common.privacy.EmailHash;

class EmailRulesTest {

	@Test
	void normalizesAndRejectsWhatIsNotAMailbox() {
		assertThat(EmailRules.normalize(" mailto:Jobs@Acme.Example ")).contains("jobs@acme.example");
		assertThat(EmailRules.normalize("logo@2x.png")).isEmpty();
		assertThat(EmailRules.normalize("bundle@1.2.3.js")).isEmpty();
		assertThat(EmailRules.normalize("a..b@acme.example")).isEmpty();
		assertThat(EmailRules.normalize("john.doe@acme.example")).isEmpty();
		assertThat(EmailRules.normalize("jobs@yourcompany.com")).isEmpty();
		assertThat(EmailRules.normalize("abc123@o123.ingest.sentry.io")).isEmpty();
		assertThat(EmailRules.normalize("x".repeat(65) + "@acme.example")).isEmpty();
		assertThat(EmailRules.normalize(null)).isEmpty();
	}

	@Test
	void judgesTheMailboxFromItsLocalPart() {
		assertThat(EmailRules.mailbox("careers@acme.example")).isEqualTo(EmailRules.Mailbox.HIRING);
		assertThat(EmailRules.mailbox("talent.acquisition@acme.example")).isEqualTo(EmailRules.Mailbox.HIRING);
		assertThat(EmailRules.mailbox("hr-india@acme.example")).isEqualTo(EmailRules.Mailbox.HIRING);
		assertThat(EmailRules.mailbox("info@acme.example")).isEqualTo(EmailRules.Mailbox.GENERAL);
		assertThat(EmailRules.mailbox("no-reply@acme.example")).isEqualTo(EmailRules.Mailbox.EXCLUDED);
		assertThat(EmailRules.mailbox("privacy@acme.example")).isEqualTo(EmailRules.Mailbox.EXCLUDED);
		assertThat(EmailRules.mailbox("support@acme.example")).isEqualTo(EmailRules.Mailbox.EXCLUDED);
		assertThat(EmailRules.mailbox("asha.rao@acme.example")).isEqualTo(EmailRules.Mailbox.PERSONAL);
	}

	@Test
	void aMailboxWithAPurposeIsNotAPerson() {
		for (String excluded : new String[] {"candidateaccommodations@acme.example", "guest.services@acme.example",
				"peoplesupport@acme.example", "acmeir@acme.example", "acme-support@acme.example"}) {
			assertThat(EmailRules.mailbox(excluded)).as(excluded).isEqualTo(EmailRules.Mailbox.EXCLUDED);
		}
		for (String general : new String[] {"info.uk@acme.example", "helloasia@acme.example", "teamtaiwan@acme.example"}) {
			assertThat(EmailRules.mailbox(general)).as(general).isEqualTo(EmailRules.Mailbox.GENERAL);
		}
		assertThat(EmailRules.mailbox("acmehr@acme.example")).isEqualTo(EmailRules.Mailbox.HIRING);
		for (String person : new String[] {"smita.singh@acme.example", "priya@acme.example", "acmeraj@acme.example"}) {
			assertThat(EmailRules.mailbox(person)).as(person).isEqualTo(EmailRules.Mailbox.PERSONAL);
		}
	}

	@Test
	void knowsPersonalAndThrowawayProviders() {
		assertThat(EmailRules.freeMail("Gmail.com")).isTrue();
		assertThat(EmailRules.freeMail("acme.example")).isFalse();
		assertThat(EmailRules.disposable("mailinator.com")).isTrue();
		assertThat(EmailRules.disposable("x.mailinator.com")).isTrue();
		assertThat(EmailRules.disposable("acme.example")).isFalse();
	}

	@Test
	void hashesAnAddressTheSameWayWhateverItsCase() {
		assertThat(EmailHash.of(" Jobs@Acme.Example ")).isEqualTo(EmailHash.of("jobs@acme.example"));
		assertThat(EmailHash.of("jobs@acme.example")).hasSize(64).matches("[0-9a-f]{64}");
		assertThat(EmailHash.valid(EmailHash.of("jobs@acme.example"))).isTrue();
		assertThat(EmailHash.valid("not-a-hash")).isFalse();
	}
}
