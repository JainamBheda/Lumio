package com.lumio.jobs.infrastructure;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Client for the Scrapy site crawl in the optional {@code crawler/} worker, which follows an employer's careers site
 * from one page (job pages and listing pages, a few levels deep) and returns the schema.org {@code JobPosting} blocks
 * it found. Off unless {@code lumio.crawler.url} is set and {@code lumio.crawler.site-crawl} is on.
 *
 * <p>The crawl obeys robots.txt for the product token {@code LumioJobDiscovery}, stays on the site, fetches only public
 * addresses and waits at least the delay it is given between requests. {@link WebPageFetcher#crawl} checks the start
 * page before and every page returned after, and only reads sites a person approved as a source.
 */
@Component
public class SiteCrawler {

	private static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private final ObjectMapper mapper;
	private final String baseUrl;
	private final String token;
	private final boolean on;
	private final int maxPages;
	private final int timeoutMillis;

	public SiteCrawler(ObjectMapper mapper, @Value("${lumio.crawler.url:}") String baseUrl,
			@Value("${lumio.crawler.token:}") String token, @Value("${lumio.crawler.site-crawl:true}") boolean on,
			@Value("${lumio.crawler.crawl-max-pages:100}") int maxPages,
			@Value("${lumio.crawler.crawl-timeout-ms:300000}") int timeoutMillis) {
		this.mapper = mapper;
		this.baseUrl = baseUrl == null ? "" : baseUrl.strip().replaceAll("/+$", "");
		this.token = token == null ? "" : token;
		this.on = on;
		this.maxPages = Math.clamp(maxPages, 1, 300);
		this.timeoutMillis = Math.clamp(timeoutMillis, 10_000, 600_000);
	}

	/** Switched off. */
	static SiteCrawler disabled() {
		return new SiteCrawler(null, "", "", false, 1, 10_000);
	}

	public boolean enabled() {
		return on && !baseUrl.isEmpty();
	}

	/** A page the crawl read and the {@code application/ld+json} blocks on it that name a JobPosting. */
	public record CrawledPage(URI uri, List<String> jsonLd) { }

	/** What a crawl found, how many pages it read and why it stopped (Scrapy's finish reason). */
	public record Crawl(List<CrawledPage> pages, int pagesCrawled, String finishReason) { }

	/**
	 * Crawls from {@code start}, waiting at least {@code delayMillis} (the site's robots.txt crawl delay, one second at
	 * the least) between requests.
	 *
	 * @throws ProviderException {@code CRAWLER_DISABLED}, {@code CRAWLER_UNAVAILABLE}, {@code CRAWL_TOO_LARGE} or
	 *         {@code CRAWL_<code>} with the worker's fixed code, such as {@code CRAWL_UNSAFE_ADDRESS}
	 */
	public Crawl crawl(URI start, long delayMillis) {
		if (!enabled()) throw new ProviderException("CRAWLER_DISABLED", 0);
		try {
			String body = mapper.writeValueAsString(Map.of("url", start.toString(), "maxPages", maxPages,
					"delayMs", Math.clamp(delayMillis, 1000L, 60_000L), "timeoutMs", timeoutMillis));
			HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/crawl"))
					.timeout(Duration.ofMillis(timeoutMillis + 30_000L))
					.header("Content-Type", "application/json").header("X-Crawler-Token", token)
					.POST(HttpRequest.BodyPublishers.ofString(body)).build();
			HttpResponse<java.io.InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
			byte[] bytes;
			try (var stream = response.body()) {
				bytes = stream.readNBytes(MAX_RESPONSE_BYTES + 1);
			}
			if (bytes.length > MAX_RESPONSE_BYTES) throw new ProviderException("CRAWL_TOO_LARGE", 0);
			JsonNode json = mapper.readTree(bytes);
			if (response.statusCode() != 200) {
				String code = json.path("detail").isString() ? json.path("detail").asString("") : "";
				throw new ProviderException("CRAWL_" + (code.matches("[A-Z_]{1,40}") ? code : "HTTP_" + response.statusCode()), 0);
			}
			List<CrawledPage> pages = new ArrayList<>();
			for (JsonNode page : json.path("pages")) {
				List<String> blocks = new ArrayList<>();
				page.path("jsonLd").forEach(block -> blocks.add(block.asString("")));
				pages.add(new CrawledPage(URI.create(page.path("url").asString("")), List.copyOf(blocks)));
			}
			return new Crawl(List.copyOf(pages), json.path("pagesCrawled").asInt(0), json.path("finishReason").asString(""));
		}
		catch (IOException | IllegalArgumentException | tools.jackson.core.JacksonException exception) {
			throw new ProviderException("CRAWLER_UNAVAILABLE", 0);
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new ProviderException("INTERRUPTED", 0);
		}
	}
}
