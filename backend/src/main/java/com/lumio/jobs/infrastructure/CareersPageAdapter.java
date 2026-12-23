package com.lumio.jobs.infrastructure;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

/**
 * A company's own careers page, read through the schema.org {@code JobPosting}
 * data it publishes for search engines. The board identifier is the page address.
 * If the page itself has no postings, up to {@link #MAX_JOB_PAGES} same-site job
 * links on it are read instead. Every request goes through {@link WebPageFetcher},
 * so robots.txt, crawl delays and address checks always apply. When the render
 * worker is configured, a page whose plain HTML has neither postings nor job links
 * is rendered with its JavaScript, at most {@link #MAX_RENDERS} times per read.
 *
 * <p>When the worker's Scrapy site crawl is on, a page with more job links than that,
 * or one where nothing above found a posting, is crawled instead: the worker follows
 * the site's job and listing pages and returns their JobPosting data, and
 * {@link WebPageFetcher#crawl} keeps only same-site pages robots.txt allows.
 *
 * <p>A linked page without JobPosting data is read by {@link CareersPageReader} where the operator has AI on.
 */
@Component
public class CareersPageAdapter implements JobSourceAdapter {

	static final int MAX_JOB_PAGES = 25;
	static final int MAX_RENDERS = 10;

	private final WebPageFetcher fetcher;
	private final JobPostingParser parser;
	private final Clock clock;
	private final CareersPageReader reader;

	/** Without reading pages with AI. */
	public CareersPageAdapter(WebPageFetcher fetcher, JobPostingParser parser, Clock clock) {
		this(fetcher, parser, clock, null);
	}

	@Autowired
	public CareersPageAdapter(WebPageFetcher fetcher, JobPostingParser parser, Clock clock, CareersPageReader reader) {
		this.fetcher = fetcher;
		this.parser = parser;
		this.clock = clock;
		this.reader = reader;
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
		int[] renders = {0};
		var index = fetcher.fetch(URI.create(boardId));
		List<JobListing> listings = parser.parse(index.html(), index.uri(), now);
		if (listings.isEmpty() && parser.jobLinks(index.html(), index.uri()).isEmpty() && fetcher.canRender()) {
			index = fetcher.render(index.uri()).page();
			renders[0]++;
			listings = parser.parse(index.html(), index.uri(), now);
		}
		if (listings.isEmpty()) {
			Map<String, JobListing> found = new LinkedHashMap<>();
			CareersPageReader.Session reading = reader == null ? null : reader.start();
			List<URI> links = parser.jobLinks(index.html(), index.uri());
			if (links.size() > MAX_JOB_PAGES) {
				if (!fetcher.canCrawl()) throw new ProviderException("TOO_MANY_JOB_PAGES", 0);
				return done(crawl(index.uri(), now));
			}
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
				List<JobListing> onPage = parser.parse(page.html(), page.uri(), now);
				if (onPage.isEmpty() && fetcher.canRender() && renders[0] < MAX_RENDERS) {
					renders[0]++;
					page = fetcher.render(page.uri()).page();
					onPage = parser.parse(page.html(), page.uri(), now);
				}
				if (onPage.isEmpty() && reading != null) {
					JobListing read = reading.read(page.uri(), page.html());
					if (read != null) onPage = List.of(read);
				}
				for (JobListing listing : onPage) found.putIfAbsent(listing.externalId(), listing);
			}
			listings = new ArrayList<>(found.values());
		}
		if (listings.isEmpty() && fetcher.canCrawl()) listings = crawl(index.uri(), now);
		return done(listings);
	}

	private static Fetched done(List<JobListing> listings) {
		if (listings.isEmpty()) throw new ProviderException("NO_STRUCTURED_JOBS", 0);
		return new Fetched(listings, 0);
	}

	/** Postings on the pages the site crawl returned, each listing once. */
	private List<JobListing> crawl(URI start, Instant now) {
		Map<String, JobListing> found = new LinkedHashMap<>();
		for (var page : fetcher.crawl(start)) {
			for (JobListing listing : parser.parseBlocks(page.jsonLd(), page.uri(), now)) {
				found.putIfAbsent(listing.externalId(), listing);
			}
		}
		return new ArrayList<>(found.values());
	}
}
