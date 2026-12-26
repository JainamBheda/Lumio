package com.lumio.contacts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class CompanyDomainsTest {

	@Test
	void reducesHostsToTheirRegistrableDomain() {
		assertThat(CompanyDomains.registrable("careers.acme.com")).isEqualTo("acme.com");
		assertThat(CompanyDomains.registrable("jobs.acme.co.in")).isEqualTo("acme.co.in");
		assertThat(CompanyDomains.registrable("acme.in")).isEqualTo("acme.in");
		assertThat(CompanyDomains.registrable("10.0.0.1")).isNull();
		assertThat(CompanyDomains.registrable("localhost")).isNull();
		assertThat(CompanyDomains.host("https://Careers.Acme.com./jobs?x=1")).isEqualTo("careers.acme.com");
		assertThat(CompanyDomains.host("not a url")).isNull();
	}

	@Test
	void prefersTheWebsiteThenTheCareersPage() {
		assertThat(CompanyDomains.infer("Acme Pay", "https://www.acmepay.in", List.of("https://careers.other.example"),
				List.of(), List.of())).contains(new CompanyDomains.Inferred("acmepay.in", CompanyDomains.Source.WEBSITE));
		// A job board is never the employer's website.
		assertThat(CompanyDomains.infer("Acme Pay", "https://boards.greenhouse.io/acmepay",
				List.of("https://jobs.acmepay.in/careers"), List.of(), List.of()))
				.contains(new CompanyDomains.Inferred("acmepay.in", CompanyDomains.Source.CAREERS_PAGE));
	}

	@Test
	void takesApplyLinksAndPostedAddressesOnlyWhenTheyCarryTheEmployersName() {
		List<String> links = List.of("https://boards.greenhouse.io/acmepay/jobs/1", "https://talentfirst.in/jobs/9",
				"https://apply.acmepay.in/role/2", "https://apply.acmepay.in/role/3");
		assertThat(CompanyDomains.infer("Acme Pay Pvt Ltd", null, List.of(), links, List.of()))
				.contains(new CompanyDomains.Inferred("acmepay.in", CompanyDomains.Source.APPLY_URL));
		assertThat(CompanyDomains.infer("Acme Pay", null, List.of(), List.of("https://talentfirst.in/jobs/9"),
				List.of("acme.hiring@gmail.com", "hr@talentfirst.in", "hr@acmepay.co.in")))
				.contains(new CompanyDomains.Inferred("acmepay.co.in", CompanyDomains.Source.POSTING_EMAIL));
		assertThat(CompanyDomains.infer("Acme Pay", null, List.of(), List.of("https://forms.gle/abc"),
				List.of("someone@gmail.com"))).isEmpty();
	}

	@Test
	void matchesTheEmployersName() {
		assertThat(CompanyDomains.carriesName("northwind.example", "Northwind Labs")).isTrue();
		assertThat(CompanyDomains.carriesName("acmepay.in", "Acme Pay Technologies")).isTrue();
		assertThat(CompanyDomains.carriesName("talentfirst.in", "Acme Pay")).isFalse();
		// Words such as "labs" or "india" alone don't make a match.
		assertThat(CompanyDomains.carriesName("labsindia.com", "Quill Labs India")).isFalse();
	}

	@Test
	void aLinkInTheTextCountsOnlyWhenTheDomainIsTheEmployersName() {
		assertThat(CompanyDomains.namedAfter("vidyawire.com", "Vidya Wires Limited")).isTrue();
		assertThat(CompanyDomains.namedAfter("marutdrones.com", "Marut")).isTrue();
		assertThat(CompanyDomains.namedAfter("alpha-sense.com", "alphasense")).isTrue();
		assertThat(CompanyDomains.namedAfter("vidya.com", "Vidya Wires Limited")).isFalse();
		assertThat(CompanyDomains.namedAfter("forbes.com", "Acme Pay")).isFalse();
		assertThat(CompanyDomains.infer("Acme Pay", null, List.of(), List.of(), List.of(),
				List.of("https://www.forbes.com/list", "https://www.acmepay.in/about", "https://www.linkedin.com/company/acmepay")))
				.contains(new CompanyDomains.Inferred("acmepay.in", CompanyDomains.Source.POSTING_LINK));
		assertThat(CompanyDomains.infer("Acme Pay", null, List.of(), List.of(), List.of(),
				List.of("https://www.forbes.com/list"))).isEmpty();
	}

	@Test
	void parsesAnOperatorsDomainAndRefusesBoardsAndMailProviders() {
		assertThat(CompanyDomains.parse("https://www.Acme.com/about")).contains("acme.com");
		assertThat(CompanyDomains.parse("careers.acme.co.in")).contains("acme.co.in");
		assertThat(CompanyDomains.parse("linkedin.com")).isEmpty();
		assertThat(CompanyDomains.parse("gmail.com")).isEmpty();
		assertThat(CompanyDomains.parse("not a domain")).isEmpty();
		assertThat(CompanyDomains.parse("")).isEmpty();
	}

	@Test
	void recognisesTheSameSite() {
		assertThat(CompanyDomains.sameSite("careers.acme.com", "acme.com")).isTrue();
		assertThat(CompanyDomains.sameSite("acme.com", "acme.com")).isTrue();
		assertThat(CompanyDomains.sameSite("notacme.com", "acme.com")).isFalse();
		assertThat(CompanyDomains.jobBoard("jobs.lever.co")).isTrue();
		assertThat(CompanyDomains.jobBoard("acme.com")).isFalse();
	}
}
