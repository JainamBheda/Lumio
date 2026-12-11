package com.lumio.contacts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Postings under src/test/resources/contacts/postings, written for these tests on reserved .example domains. */
class JobPostContactExtractorTest {

	private static final String URL = "https://northwind.example/careers/1";

	@Test
	void keepsANamedRecruiterWithTheirRole() {
		List<FoundAddress> found = JobPostContactExtractor.extract(posting("named-recruiter.txt"), URL);

		assertThat(found).singleElement().satisfies(address -> {
			assertThat(address.email()).isEqualTo("asha.rao@northwind.example");
			assertThat(address.name()).isEqualTo("Asha Rao");
			assertThat(address.role()).isEqualTo("Talent Partner");
			assertThat(address.type()).isEqualTo(ContactType.RECRUITER);
			assertThat(address.how()).isEqualTo(FoundAddress.How.TEXT);
			assertThat(address.sourceUrl()).isEqualTo(URL);
			assertThat(address.evidence()).startsWith("Write to Asha Rao");
		});
	}

	@Test
	void readsAnAddressSpelledOutForApplicants() {
		List<FoundAddress> found = JobPostContactExtractor.extract(posting("spelled-inbox.txt"), URL);

		assertThat(found).singleElement().satisfies(address -> {
			assertThat(address.email()).isEqualTo("careers@northwind.example");
			assertThat(address.type()).isEqualTo(ContactType.GENERIC_INBOX);
			assertThat(address.how()).isEqualTo(FoundAddress.How.SPELLED_OUT);
			assertThat(address.named()).isFalse();
		});
	}

	@Test
	void leavesOutAddressesForOtherPurposesPlaceholdersAndFileNames() {
		List<FoundAddress> found = JobPostContactExtractor.extract(posting("other-purposes.txt"), URL);

		// Accommodation, fraud, privacy and no-reply addresses, the logo file and the template address are all left out.
		assertThat(found).extracting(FoundAddress::email).containsExactly("jobs@quillstone.example");
		assertThat(found.get(0).type()).isEqualTo(ContactType.GENERIC_INBOX);
	}

	@Test
	void namesAHiringManagerAndKeepsTheBestReadingOfARepeatedAddress() {
		List<FoundAddress> found = JobPostContactExtractor.extract(posting("hiring-manager.txt"), URL);

		assertThat(found).extracting(FoundAddress::email)
				.containsExactly("meera@brightpath.example", "hello@brightpath.example");
		assertThat(found.get(0).type()).isEqualTo(ContactType.HIRING_MANAGER);
		assertThat(found.get(0).name()).isEqualTo("Meera Iyer");
		assertThat(found.get(1).type()).isEqualTo(ContactType.GENERAL_INBOX);
	}

	@Test
	void keepsANameOnlyWhenTheAddressCarriesIt() {
		List<FoundAddress> found = JobPostContactExtractor.extract(
				"Send your resume to Priya Raman at talent.team7@acme.example", URL);

		assertThat(found).singleElement().satisfies(address -> {
			assertThat(address.name()).isNull();
			assertThat(address.type()).isEqualTo(ContactType.GENERIC_INBOX);
		});
		assertThat(JobPostContactExtractor.extract("Contact Priya Raman at priya.r@acme.example to apply.", URL))
				.singleElement().satisfies(address -> {
					assertThat(address.name()).isEqualTo("Priya Raman");
					assertThat(address.type()).isEqualTo(ContactType.RECRUITER);
				});
	}

	@Test
	void handlesEmptyTextAndListsEveryAddress() {
		assertThat(JobPostContactExtractor.extract(null, URL)).isEmpty();
		assertThat(JobPostContactExtractor.extract("  ", URL)).isEmpty();
		assertThat(JobPostContactExtractor.addresses("Mail HR@Acme.example or noreply@acme.example; logo@2x.png"))
				.containsExactly("hr@acme.example", "noreply@acme.example");
	}

	static String posting(String name) {
		try (InputStream in = JobPostContactExtractorTest.class.getResourceAsStream("/contacts/postings/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
