package com.lumio.contacts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

/** Pages under src/test/resources/contacts/sites, written for these tests on reserved .example domains. */
class SiteContactExtractorTest {

	@Test
	void readsStructuredDataMailtoLinksAndVisibleTextOnACareersPage() {
		var contacts = SiteContactExtractor.extract(page("careers.html"), URI.create("https://brightpath.example/careers"));

		// Support and press addresses, and addresses inside scripts and styles, are not read.
		assertThat(contacts.addresses()).extracting(FoundAddress::email).containsExactly(
				"people.ops@brightpath.example", "jobs@brightpath.example", "ravi.menon@brightpath.example");
		assertThat(contacts.addresses().get(0)).satisfies(address -> {
			assertThat(address.type()).isEqualTo(ContactType.GENERIC_INBOX);
			assertThat(address.how()).isEqualTo(FoundAddress.How.STRUCTURED_DATA);
			assertThat(address.evidence()).isEqualTo("Contact point in the page's structured data: HR");
		});
		assertThat(contacts.addresses().get(1).how()).isEqualTo(FoundAddress.How.MAILTO);
		assertThat(contacts.addresses().get(2)).satisfies(address -> {
			assertThat(address.type()).isEqualTo(ContactType.RECRUITER);
			assertThat(address.name()).isEqualTo("Ravi Menon");
			assertThat(address.role()).isEqualTo("Recruiter");
			assertThat(address.sourceUrl()).isEqualTo("https://brightpath.example/careers");
		});
		// The address the site protects from automated readers is counted, never decoded.
		assertThat(contacts.hidden()).isEqualTo(1);
	}

	@Test
	void decodesEntitiesAndLeavesOutSupportAndVendorAddressesOnAContactPage() {
		var contacts = SiteContactExtractor.extract(page("contact.html"), URI.create("https://northwind.example/contact"));

		assertThat(contacts.addresses()).extracting(FoundAddress::email)
				.containsExactly("hello@northwind.example", "careers@northwind.example");
		assertThat(contacts.addresses()).extracting(FoundAddress::type)
				.containsExactly(ContactType.GENERAL_INBOX, ContactType.GENERIC_INBOX);
		assertThat(contacts.hidden()).isZero();
	}

	@Test
	void ranksSameSiteContactCareersAboutAndTeamPagesAndSkipsJobBoards() {
		var pages = SiteContactExtractor.contactPages(page("contact.html"), URI.create("https://northwind.example/contact"),
				"northwind.example");

		assertThat(pages).extracting(URI::toString).containsExactly("https://northwind.example/contact-us",
				"https://northwind.example/careers", "https://northwind.example/about-us", "https://northwind.example/our-team");
	}

	@Test
	void visibleTextDropsMarkupScriptsAndStyles() {
		String text = SiteContactExtractor.visibleText("<p>One &amp; two</p><script>x@y.example</script><div>Three&nbsp;four</div>");

		assertThat(text).isEqualTo("One & two\nThree four\n");
		assertThat(SiteContactExtractor.extract(null, URI.create("https://a.example/")).addresses()).isEmpty();
	}

	static String page(String name) {
		try (InputStream in = SiteContactExtractorTest.class.getResourceAsStream("/contacts/sites/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
