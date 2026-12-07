package com.lumio.contacts.domain;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads a few pages of an employer's own site for published hiring addresses: the home page, then the contact,
 * careers, about and team pages it links to. If it links to none, /contact and /careers are tried. It stops as soon
 * as a hiring inbox or a named hiring person on the employer's domain turns up, and never reads more than
 * {@code maxPages} pages.
 */
public final class SiteWalk {

	public enum Status {
		/** At least one usable address. */
		FOUND,
		/** Pages were read and showed no usable address. */
		NONE,
		/** robots.txt or the address rules don't allow reading the site. */
		BLOCKED,
		/** The site couldn't be reached. */
		FAILED
	}

	public record Outcome(Status status, List<FoundAddress> addresses, int pagesRead, int hidden, String detail) { }

	private static final List<String> GUESSED_PATHS = List.of("/contact", "/careers");

	private SiteWalk() {
	}

	public static Outcome walk(String domain, SiteReader reader, int maxPages) {
		SiteReader.Page bare = reader.read(URI.create("https://" + domain + "/"));
		SiteReader.Page home = bare.ok() || bare.blocked() ? bare : reader.read(URI.create("https://www." + domain + "/"));
		if (!home.ok()) {
			return home.blocked()
					? new Outcome(Status.BLOCKED, List.of(), 0, 0, "The site's robots.txt doesn't allow reading it.")
					: new Outcome(Status.FAILED, List.of(), 0, 0, "The site couldn't be read (" + home.error() + ").");
		}
		Map<String, FoundAddress> found = new LinkedHashMap<>();
		int pages = 1;
		int hidden = add(found, home);
		int blocked = 0;

		Deque<URI> queue = new ArrayDeque<>(SiteContactExtractor.contactPages(home.html(), home.uri(), domain));
		if (queue.isEmpty()) GUESSED_PATHS.forEach(path -> queue.add(home.uri().resolve(path)));
		Set<URI> seen = new LinkedHashSet<>(List.of(home.uri()));
		int requests = 1;
		// Missing pages cost a request too, so requests are capped as well as pages read.
		while (!queue.isEmpty() && pages < maxPages && requests < maxPages + 2 && !enough(found.values(), domain)) {
			URI next = queue.poll();
			if (!seen.add(next)) continue;
			requests++;
			SiteReader.Page page = reader.read(next);
			if (page.blocked()) blocked++;
			if (!page.ok()) continue;
			pages++;
			hidden += add(found, page);
		}
		List<FoundAddress> addresses = new ArrayList<>(found.values());
		StringBuilder detail = new StringBuilder("Read ").append(pages).append(pages == 1 ? " page" : " pages")
				.append("; found ").append(addresses.size()).append(addresses.size() == 1 ? " address" : " addresses");
		if (hidden > 0) detail.append("; ").append(hidden).append(" hidden from automated readers and left alone");
		if (blocked > 0) detail.append("; ").append(blocked).append(" not allowed by robots.txt");
		detail.append('.');
		return new Outcome(addresses.isEmpty() ? Status.NONE : Status.FOUND, addresses, pages, hidden, detail.toString());
	}

	private static int add(Map<String, FoundAddress> found, SiteReader.Page page) {
		SiteContactExtractor.PageContacts contacts = SiteContactExtractor.extract(page.html(), page.uri());
		contacts.addresses().forEach(address -> JobPostContactExtractor.keepBest(found, address));
		return contacts.hidden();
	}

	/** A hiring inbox, or a named hiring person, on the employer's own domain. */
	static boolean enough(Iterable<FoundAddress> addresses, String domain) {
		for (FoundAddress address : addresses) {
			if (!CompanyDomains.sameSite(address.domain(), domain)) continue;
			if (address.type() == ContactType.GENERIC_INBOX) return true;
			if (address.named() && (address.type() == ContactType.RECRUITER || address.type() == ContactType.HIRING_MANAGER)) {
				return true;
			}
		}
		return false;
	}
}
