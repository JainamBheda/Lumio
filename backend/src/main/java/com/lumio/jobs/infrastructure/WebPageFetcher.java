package com.lumio.jobs.infrastructure;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.jobs.domain.RobotsRules;

/**
 * Fetches public careers pages politely: only http(s) on public addresses, only
 * where robots.txt allows this crawler, at the site's crawl delay, following at
 * most five redirects and checking each hop. It never sends cookies or
 * credentials. {@link #render} runs a page's JavaScript through the optional
 * {@link PageRenderer} worker under the same rules, and {@link #crawl} asks the
 * worker's Scrapy crawler to follow a careers site, checking what comes back.
 */
@Component
public class WebPageFetcher {

	public static final int MAX_PAGE_BYTES = 5 * 1024 * 1024;
	private static final int MAX_ROBOTS_BYTES = 512 * 1024;
	private static final int MAX_REDIRECTS = 5;
	private static final Duration ROBOTS_TTL = Duration.ofHours(24);

	private final ProviderClient client;
	private final PageRenderer renderer;
	private final SiteCrawler crawler;
	private final boolean allowPrivateHosts;
	private final Map<String, CachedRobots> robots = new ConcurrentHashMap<>();

	@Autowired
	public WebPageFetcher(ProviderClient client, PageRenderer renderer, SiteCrawler crawler,
			@Value("${lumio.jobs.allow-private-hosts:false}") boolean allowPrivateHosts) {
		this.client = client;
		this.renderer = renderer;
		this.crawler = crawler;
		this.allowPrivateHosts = allowPrivateHosts;
	}

	/** With a render worker but no site crawl. */
	public WebPageFetcher(ProviderClient client, PageRenderer renderer, boolean allowPrivateHosts) {
		this(client, renderer, SiteCrawler.disabled(), allowPrivateHosts);
	}

	/** Without a render worker. */
	public WebPageFetcher(ProviderClient client, boolean allowPrivateHosts) {
		this(client, new PageRenderer(null, "", "", 30_000), allowPrivateHosts);
	}

	public boolean canRender() {
		return renderer.enabled();
	}

	public boolean canCrawl() {
		return crawler.enabled();
	}

	/**
	 * Has the worker crawl a careers site from {@code start} (an approved source's page) at the site's crawl delay.
	 * The start page must be safe and allowed by robots.txt; of the pages returned, only those on the same site
	 * (the start host or its subdomains, ignoring "www."), on public addresses and allowed by robots.txt are kept.
	 *
	 * @throws ProviderException {@code ROBOTS_DISALLOWED}, {@code UNSAFE_ADDRESS} or a {@link SiteCrawler} failure
	 */
	public List<SiteCrawler.CrawledPage> crawl(URI start) {
		requireSafe(start);
		RobotsRules rules = rules(start);
		if (!rules.allows(pathAndQuery(start))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
		// The crawl's first request comes from the worker; this keeps it apart from the last one sent from here.
		client.waitForSlot(start.getAuthority(), rules.crawlDelayMillis());
		String site = siteHost(start);
		return crawler.crawl(start, rules.crawlDelayMillis()).pages().stream()
				.filter(page -> page.uri().getHost() != null && onSite(page.uri().getHost(), site))
				.filter(page -> allowed(page.uri()))
				.toList();
	}

	private static String siteHost(URI uri) {
		String host = uri.getHost().toLowerCase(Locale.ROOT);
		return host.startsWith("www.") ? host.substring(4) : host;
	}

	private static boolean onSite(String host, String site) {
		String lower = host.toLowerCase(Locale.ROOT);
		return lower.equals(site) || lower.endsWith("." + site);
	}

	/** A rendered page and the addresses it requested while loading, such as job board APIs. */
	public record RenderedPage(Page page, List<String> requestUrls) { }

	/**
	 * Renders a page with its JavaScript. robots.txt and the address rules are checked
	 * for the requested page and again for wherever the browser ended up.
	 */
	public RenderedPage render(URI uri) {
		requireSafe(uri);
		RobotsRules rules = rules(uri);
		if (!rules.allows(pathAndQuery(uri))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
		client.waitForSlot(uri.getAuthority(), rules.crawlDelayMillis());
		PageRenderer.Rendered rendered = renderer.render(uri);
		URI end = rendered.finalUri();
		requireSafe(end);
		if (!end.equals(uri) && !rules(end).allows(pathAndQuery(end))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
		if (rendered.status() < 200 || rendered.status() >= 300) throw new ProviderException("HTTP_" + rendered.status(), 0);
		return new RenderedPage(new Page(end, rendered.html()), rendered.requestUrls());
	}

	/** A fetched HTML page and the address it was finally served from. */
	public record Page(URI uri, String html) { }

	/**
	 * @throws ProviderException {@code ROBOTS_DISALLOWED}, {@code UNSAFE_ADDRESS},
	 *         {@code NOT_HTML}, {@code TOO_MANY_REDIRECTS} or {@code HTTP_<status>}
	 */
	public Page fetch(URI start) {
		URI uri = start;
		for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
			requireSafe(uri);
			RobotsRules rules = rules(uri);
			if (!rules.allows(pathAndQuery(uri))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
			var response = client.fetchText(uri, "text/html,application/xhtml+xml", MAX_PAGE_BYTES, rules.crawlDelayMillis());
			int status = response.status();
			if (status >= 300 && status < 400 && response.location() != null) {
				uri = uri.resolve(response.location().strip());
				continue;
			}
			if (status < 200 || status >= 300) throw new ProviderException("HTTP_" + status, response.rateLimitResponses());
			String type = response.contentType().toLowerCase(Locale.ROOT);
			if (!type.isEmpty() && !type.contains("html")) throw new ProviderException("NOT_HTML", 0);
			return new Page(uri, response.body());
		}
		throw new ProviderException("TOO_MANY_REDIRECTS", 0);
	}

	/** An image's bytes and the address they were served from. */
	public record Image(URI uri, byte[] bytes) { }

	/**
	 * Reads an image under the same rules as pages. Every hop, redirects included, must satisfy {@code onSite} (such as
	 * "on the employer's own domain"). SVG and anything not served as an image are refused; the caller still checks
	 * the bytes.
	 *
	 * @throws ProviderException {@code OFF_SITE}, {@code NOT_IMAGE}, {@code ROBOTS_DISALLOWED}, {@code UNSAFE_ADDRESS},
	 *         {@code TOO_MANY_REDIRECTS}, {@code HTTP_<status>} or a too-large response
	 */
	public Image fetchImage(URI start, java.util.function.Predicate<URI> onSite, int maxBytes) {
		URI uri = start;
		for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
			if (!onSite.test(uri)) throw new ProviderException("OFF_SITE", 0);
			requireSafe(uri);
			RobotsRules rules = rules(uri);
			if (!rules.allows(pathAndQuery(uri))) throw new ProviderException("ROBOTS_DISALLOWED", 0);
			var response = client.fetchBytes(uri, "image/png,image/jpeg,image/gif,image/webp,image/x-icon,*/*;q=0.1",
					maxBytes, rules.crawlDelayMillis());
			int status = response.status();
			if (status >= 300 && status < 400 && response.location() != null) {
				uri = uri.resolve(response.location().strip());
				continue;
			}
			if (status < 200 || status >= 300) throw new ProviderException("HTTP_" + status, response.rateLimitResponses());
			String type = response.contentType().toLowerCase(Locale.ROOT);
			boolean image = type.isEmpty() || type.startsWith("image/") || type.startsWith("application/octet-stream");
			if (!image || type.contains("svg")) throw new ProviderException("NOT_IMAGE", 0);
			return new Image(uri, response.body());
		}
		throw new ProviderException("TOO_MANY_REDIRECTS", 0);
	}

	/** Whether robots.txt lets this crawler read the address. Unsafe addresses are never allowed. */
	public boolean allowed(URI uri) {
		try {
			requireSafe(uri);
			return rules(uri).allows(pathAndQuery(uri));
		}
		catch (ProviderException exception) {
			return false;
		}
	}

	/** Rules per origin, cached for a day. A server error or timeout means nothing may be fetched. */
	RobotsRules rules(URI uri) {
		String origin = uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getRawAuthority().toLowerCase(Locale.ROOT);
		CachedRobots cached = robots.get(origin);
		if (cached != null && cached.expires().isAfter(Instant.now())) return cached.rules();
		RobotsRules rules = load(URI.create(origin + "/robots.txt"));
		robots.put(origin, new CachedRobots(rules, Instant.now().plus(ROBOTS_TTL)));
		return rules;
	}

	private RobotsRules load(URI uri) {
		try {
			for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
				requireSafe(uri);
				var response = client.fetchText(uri, "text/plain", MAX_ROBOTS_BYTES, 0);
				int status = response.status();
				if (status >= 300 && status < 400 && response.location() != null) {
					uri = uri.resolve(response.location().strip());
					continue;
				}
				if (status >= 200 && status < 300) return RobotsRules.parse(response.body(), ProviderClient.AGENT_TOKEN);
				// RFC 9309: an unavailable robots.txt (4xx) allows everything.
				return status >= 400 && status < 500 ? RobotsRules.allowAll() : RobotsRules.disallowAll();
			}
		}
		catch (ProviderException exception) {
			// Unreachable (5xx, 429, connection): assume complete disallow.
		}
		return RobotsRules.disallowAll();
	}

	private void requireSafe(URI uri) {
		String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
		if (!List.of("http", "https").contains(scheme) || uri.getHost() == null || uri.getRawUserInfo() != null) {
			throw new ProviderException("UNSAFE_ADDRESS", 0);
		}
		if (allowPrivateHosts) return;
		try {
			for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
				if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
						|| address.isAnyLocalAddress() || address.isMulticastAddress() || uniqueLocal(address)) {
					throw new ProviderException("UNSAFE_ADDRESS", 0);
				}
			}
		}
		catch (UnknownHostException exception) {
			throw new ProviderException("CONNECTION_FAILED", 0);
		}
	}

	/** IPv6 fc00::/7, which Java does not report as site-local. */
	private static boolean uniqueLocal(InetAddress address) {
		byte[] bytes = address.getAddress();
		return bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
	}

	private static String pathAndQuery(URI uri) {
		String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
		return uri.getRawQuery() == null ? path : path + "?" + uri.getRawQuery();
	}

	private record CachedRobots(RobotsRules rules, Instant expires) { }
}
