package com.lumio.jobs.api;

import java.net.URI;

import org.springframework.stereotype.Service;

import com.lumio.jobs.infrastructure.ProviderException;
import com.lumio.jobs.infrastructure.WebPageFetcher;

/**
 * Reads one public page for another module with the same rules job ingestion follows: robots.txt for this
 * crawler, public addresses only, the site's crawl delay, no cookies or credentials.
 */
@Service
public class PublicPageReader {

	private final WebPageFetcher fetcher;

	public PublicPageReader(WebPageFetcher fetcher) {
		this.fetcher = fetcher;
	}

	/** The page and where it was served from, or an error code such as {@code ROBOTS_DISALLOWED} or {@code HTTP_404}. */
	public record Result(URI uri, String html, String error) { }

	public Result read(URI uri) {
		try {
			WebPageFetcher.Page page = fetcher.fetch(uri);
			return new Result(page.uri(), page.html(), null);
		}
		catch (ProviderException exception) {
			return new Result(uri, null, exception.getMessage());
		}
		catch (RuntimeException exception) {
			return new Result(uri, null, "FAILED");
		}
	}
}
