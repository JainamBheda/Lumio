package com.lumio.jobs.infrastructure;

import java.net.URI;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.JobSourceType;

/** Reads the website an employer gives on its job board, under the rules every page read follows (robots.txt included). */
@Component
public class BoardWebsiteReader {

	private static final Logger log = LoggerFactory.getLogger(BoardWebsiteReader.class);

	private final WebPageFetcher pages;

	public BoardWebsiteReader(WebPageFetcher pages) {
		this.pages = pages;
	}

	/** Empty when the platform names none, the employer gave none, or the page can't or mustn't be read. */
	public Optional<String> read(JobSourceType provider, String boardId) {
		Optional<URI> page = BoardWebsite.page(provider, boardId);
		if (page.isEmpty()) return Optional.empty();
		try {
			String html = pages.fetch(page.get()).html();
			return JobSourceAdapter.noindex(html) ? Optional.empty() : BoardWebsite.read(provider, html);
		}
		catch (ProviderException exception) {
			log.debug("Board page not read for its website (provider={}, reason={})", provider, exception.getMessage());
			return Optional.empty();
		}
	}
}
