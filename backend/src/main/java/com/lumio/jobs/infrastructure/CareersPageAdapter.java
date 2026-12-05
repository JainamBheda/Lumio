package com.lumio.jobs.infrastructure;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

/**
 * A company's own careers page, read through the schema.org {@code JobPosting}
 * data it publishes for search engines. The board identifier is the page address.
 * If the page itself has no postings, up to {@link #MAX_JOB_PAGES} same-site job
 * links on it are read instead. Every request goes through {@link WebPageFetcher},
 * so robots.txt, crawl delays and address checks always apply.
 */
@Component
public class CareersPageAdapter implements JobSourceAdapter {

	static final int MAX_JOB_PAGES = 25;

	private final WebPageFetcher fetcher;
	private final JobPostingParser parser;
	private final Clock clock;

	public CareersPageAdapter(WebPageFetcher fetcher, JobPostingParser parser, Clock clock) {
		this.fetcher = fetcher;
		this.parser = parser;
		this.clock = clock;
	}

	@Override
	public JobSourceType type() {
		return JobSourceType.CAREERS_PAGE;
	}

	/**
	 * Fails instead of returning a partial or empty list, because an empty result
	 * would close every listing from this page.
	 */
	@Override
	public Fetched fetch(String boardId) {
		Instant now = clock.instant();
		var index = fetcher.fetch(URI.create(boardId));
		List<JobListing> listings = parser.parse(index.html(), index.uri(), now);
		if (listings.isEmpty()) {
			Map<String, JobListing> found = new LinkedHashMap<>();
			List<URI> links = parser.jobLinks(index.html(), index.uri());
			if (links.size() > MAX_JOB_PAGES) throw new ProviderException("TOO_MANY_JOB_PAGES", 0);
			for (URI link : links) {
				// A page robots.txt closes to us is not read, and nothing from it is kept.
				if (!fetcher.allowed(link)) continue;
				WebPageFetcher.Page page;
				try {
					page = fetcher.fetch(link);
				}
				catch (ProviderException exception) {
					// A linked page that no longer exists holds no opening; any other failure stops the run.
					if (List.of("HTTP_404", "HTTP_410").contains(exception.getMessage())) continue;
					throw exception;
				}
				for (JobListing listing : parser.parse(page.html(), page.uri(), now)) found.putIfAbsent(listing.externalId(), listing);
			}
			listings = new ArrayList<>(found.values());
		}
		if (listings.isEmpty()) throw new ProviderException("NO_STRUCTURED_JOBS", 0);
		return new Fetched(listings, 0);
	}
}
