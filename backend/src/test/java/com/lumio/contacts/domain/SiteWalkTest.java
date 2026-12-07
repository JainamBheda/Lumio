package com.lumio.contacts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class SiteWalkTest {

	@Test
	void stopsAsSoonAsAHiringInboxTurnsUp() {
		FakeSite site = new FakeSite()
				.page("https://acme.example/", "<a href='/about'>About</a><a href='/careers'>Careers</a><a href='/contact'>Contact</a>")
				.page("https://acme.example/contact", "<p>Say hi: hello@acme.example</p>")
				.page("https://acme.example/careers", "<p>Apply at jobs@acme.example</p>")
				.page("https://acme.example/about", "<p>We started in 2019.</p>");

		SiteWalk.Outcome outcome = SiteWalk.walk("acme.example", site, 6);

		assertThat(outcome.status()).isEqualTo(SiteWalk.Status.FOUND);
		assertThat(outcome.addresses()).extracting(FoundAddress::email)
				.containsExactly("hello@acme.example", "jobs@acme.example");
		// Contact first, then careers; the about page is never read.
		assertThat(site.requested).containsExactly("https://acme.example/", "https://acme.example/contact",
				"https://acme.example/careers");
		assertThat(outcome.pagesRead()).isEqualTo(3);
		assertThat(outcome.detail()).isEqualTo("Read 3 pages; found 2 addresses.");
	}

	@Test
	void triesWwwAndCommonPathsWhenTheHomePageLinksNowhere() {
		FakeSite site = new FakeSite()
				.fail("https://acme.example/", "CONNECTION_FAILED")
				.page("https://www.acme.example/", "<p>Welcome</p>")
				.page("https://www.acme.example/careers", "<p>Write to careers@acme.example</p>");

		SiteWalk.Outcome outcome = SiteWalk.walk("acme.example", site, 6);

		assertThat(outcome.status()).isEqualTo(SiteWalk.Status.FOUND);
		assertThat(site.requested).containsExactly("https://acme.example/", "https://www.acme.example/",
				"https://www.acme.example/contact", "https://www.acme.example/careers");
		assertThat(outcome.pagesRead()).isEqualTo(2);
	}

	@Test
	void respectsRobotsAndReportsUnreachableSites() {
		FakeSite blocked = new FakeSite().fail("https://acme.example/", "ROBOTS_DISALLOWED");
		assertThat(SiteWalk.walk("acme.example", blocked, 6).status()).isEqualTo(SiteWalk.Status.BLOCKED);
		assertThat(blocked.requested).containsExactly("https://acme.example/");

		FakeSite down = new FakeSite();
		SiteWalk.Outcome outcome = SiteWalk.walk("acme.example", down, 6);
		assertThat(outcome.status()).isEqualTo(SiteWalk.Status.FAILED);
		assertThat(outcome.detail()).contains("HTTP_404");
	}

	@Test
	void neverReadsMoreThanTheLimit() {
		StringBuilder links = new StringBuilder();
		FakeSite site = new FakeSite();
		for (int i = 0; i < 10; i++) {
			links.append("<a href='/team-").append(i).append("'>Team ").append(i).append("</a>");
			site.page("https://acme.example/team-" + i, "<p>Nothing here</p>");
		}
		site.page("https://acme.example/", links.toString());

		SiteWalk.Outcome outcome = SiteWalk.walk("acme.example", site, 4);

		assertThat(outcome.status()).isEqualTo(SiteWalk.Status.NONE);
		assertThat(outcome.pagesRead()).isEqualTo(4);
		assertThat(site.requested).hasSize(4);
	}

	@Test
	void anAddressOnAnotherDomainDoesNotEndTheWalk() {
		FakeSite site = new FakeSite()
				.page("https://acme.example/", "<a href='/contact'>Contact</a><a href='/careers'>Careers</a>")
				.page("https://acme.example/contact", "<p>Our agency: jobs@staffing.example</p>")
				.page("https://acme.example/careers", "<p>Apply: careers@acme.example</p>");

		SiteWalk.Outcome outcome = SiteWalk.walk("acme.example", site, 6);

		assertThat(outcome.addresses()).extracting(FoundAddress::email)
				.containsExactly("jobs@staffing.example", "careers@acme.example");
		assertThat(site.requested).hasSize(3);
	}

	/** Pages by address; anything else is a 404. Records what was asked for. */
	static final class FakeSite implements SiteReader {

		private final Map<String, Page> pages = new HashMap<>();
		final List<String> requested = new ArrayList<>();

		FakeSite page(String url, String html) {
			pages.put(url, new Page(URI.create(url), "<html><body>" + html + "</body></html>", null));
			return this;
		}

		FakeSite fail(String url, String error) {
			pages.put(url, Page.failed(URI.create(url), error));
			return this;
		}

		@Override
		public Page read(URI uri) {
			requested.add(uri.toString());
			return pages.getOrDefault(uri.toString(), Page.failed(uri, "HTTP_404"));
		}
	}
}
