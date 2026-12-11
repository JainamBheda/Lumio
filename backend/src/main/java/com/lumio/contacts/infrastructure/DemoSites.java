package com.lumio.contacts.infrastructure;

import java.net.URI;
import java.util.Locale;
import java.util.Map;

import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.lumio.contacts.domain.MailDomainChecker;
import com.lumio.contacts.domain.SiteReader;

/**
 * DEVELOPMENT ONLY ({@code seed} profile). Serves the made-up employers' pages and says their {@code .example}
 * domains receive mail, so the demo never reaches the network. Every other domain goes to the real reader and DNS.
 */
public final class DemoSites {

	private static final Map<String, String> PAGES = Map.of(
			"https://northwind.example/", page("Northwind Labs", "<a href=\"/careers\">Careers</a> <a href=\"/contact\">Contact</a>"),
			"https://northwind.example/careers", page("Careers at Northwind", "<p>See our open roles below.</p>"),
			"https://northwind.example/contact", page("Contact", "<p>General questions: hello@northwind.example</p>"),
			"https://brightpath.example/", page("Brightpath Analytics", "<a href=\"/careers\">Join us</a>"),
			"https://brightpath.example/careers", page("Join Brightpath",
					"<p>We hire twice a year. Send your CV to <a href=\"mailto:jobs@brightpath.example\">jobs@brightpath.example</a>.</p>"),
			"https://quillstone.example/", page("Quillstone Studio", "<p>Design for clinics.</p>"));

	private DemoSites() {
	}

	private static String page(String title, String body) {
		return "<!doctype html><html><head><title>" + title + "</title></head><body><h1>" + title + "</h1>" + body
				+ "</body></html>";
	}

	private static boolean demo(String host) {
		return host != null && host.toLowerCase(Locale.ROOT).endsWith(".example");
	}

	@Component
	@Primary
	@Profile("seed")
	static class Reader implements SiteReader {

		private final JobsSiteReader real;

		Reader(JobsSiteReader real) {
			this.real = real;
		}

		@Override
		public Page read(URI uri) {
			if (!demo(uri.getHost())) return real.read(uri);
			String key = uri.getScheme() + "://" + uri.getHost() + (uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath());
			String html = PAGES.get(key);
			return html == null ? Page.failed(uri, "HTTP_404") : new Page(uri, html, null);
		}
	}

	@Component
	@Primary
	@Profile("seed")
	static class MailDomains implements MailDomainChecker {

		private final DnsMailDomainChecker real;

		MailDomains(DnsMailDomainChecker real) {
			this.real = real;
		}

		@Override
		public Boolean acceptsMail(String domain) {
			return demo(domain) ? Boolean.TRUE : real.acceptsMail(domain);
		}
	}
}
