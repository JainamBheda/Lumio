package com.lumio.contacts.infrastructure;

import java.net.URI;

import org.springframework.stereotype.Component;

import com.lumio.contacts.domain.SiteReader;
import com.lumio.jobs.api.PublicPageReader;

/** Reads employer pages through the jobs module's polite fetcher, so the crawler rules live in one place. */
@Component
public class JobsSiteReader implements SiteReader {

	private final PublicPageReader pages;

	public JobsSiteReader(PublicPageReader pages) {
		this.pages = pages;
	}

	@Override
	public Page read(URI uri) {
		PublicPageReader.Result result = pages.read(uri);
		return result.error() == null ? new Page(result.uri(), result.html(), null) : Page.failed(result.uri(), result.error());
	}
}
