package com.lumio.jobs.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import com.lumio.jobs.domain.JobListing;
import com.lumio.jobs.domain.JobSourceType;

import tools.jackson.databind.json.JsonMapper;

/** Careers pages and discovery against a local site, with robots.txt, redirects and failures. */
class CareersPageAdapterTest {

	private static final Clock NOW = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC);

	/** path → "STATUS[|Location] body"; an absent path is a 404. */
	private final Map<String, String> site = new ConcurrentHashMap<>();
	private final List<String> requests = new CopyOnWriteArrayList<>();
	private final JsonMapper mapper = new JsonMapper();
	private final ProviderClient client = new ProviderClient(mapper, 0, 0);
	private HttpServer server;
	private String base;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			String path = exchange.getRequestURI().toString();
			requests.add(path);
			String reply = site.getOrDefault(path, "404 missing");
			String[] parts = reply.split(" ", 2);
			String[] status = parts[0].split("\\|");
			if (status.length > 1) exchange.getResponseHeaders().add("Location", status[1]);
			exchange.getResponseHeaders().add("Content-Type", path.endsWith(".txt") ? "text/plain" : "text/html; charset=utf-8");
			byte[] body = parts[1].getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(Integer.parseInt(status[0]), body.length);
			try (var out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void readsPostingsOnTheCareersPageAfterARedirect() {
		site.put("/careers", "301|/careers/ moved");
		site.put("/careers/", "200 " + posting("Backend Engineer", "BE-1"));

		var listings = adapter(true).fetch(base + "/careers").listings();

		assertThat(listings).extracting(JobListing::externalId).containsExactly("id:BE-1");
		assertThat(requests).contains("/robots.txt", "/careers", "/careers/");
	}

	@Test
	void followsJobLinksWhenTheIndexHasNoPostingsAndSkipsVanishedOrDisallowedPages() {
		site.put("/robots.txt", "200 User-agent: *\nDisallow: /careers/internal");
		site.put("/careers", "200 <a href='/careers/a'>A</a><a href='/careers/gone'>Gone</a><a href='/careers/internal'>I</a>");
		site.put("/careers/a", "200 " + posting("Analyst", "A-1"));
		site.put("/careers/internal", "200 " + posting("Internal", "I-1"));

		var listings = adapter(true).fetch(base + "/careers").listings();

		assertThat(listings).extracting(JobListing::title).containsExactly("Analyst");
		assertThat(requests).doesNotContain("/careers/internal");
	}

	@Test
	void robotsDisallowStopsTheReadAndAnUnreachableRobotsFileMeansDisallow() {
		site.put("/robots.txt", "200 User-agent: LumioJobDiscovery\nDisallow: /");
		site.put("/careers", "200 " + posting("Engineer", "E-1"));

		assertThatThrownBy(() -> adapter(true).fetch(base + "/careers")).hasMessage("ROBOTS_DISALLOWED");
		assertThat(requests).containsExactly("/robots.txt");

		site.put("/robots.txt", "503 down");
		assertThatThrownBy(() -> adapter(true).fetch(base + "/careers")).hasMessage("ROBOTS_DISALLOWED");
	}

	@Test
	void anEmptyPageOrAFailedJobPageFailsTheRunInsteadOfClosingListings() {
		site.put("/careers", "200 <p>We are hiring soon.</p>");
		assertThatThrownBy(() -> adapter(true).fetch(base + "/careers")).hasMessage("NO_STRUCTURED_JOBS");

		site.put("/careers", "200 <a href='/jobs/1'>One</a>");
		site.put("/jobs/1", "403 forbidden");
		assertThatThrownBy(() -> adapter(true).fetch(base + "/careers")).hasMessage("HTTP_403");
	}

	@Test
	void privateAddressesAndOtherSchemesAreRefused() {
		site.put("/careers", "200 " + posting("Engineer", "E-1"));

		assertThatThrownBy(() -> adapter(false).fetch(base + "/careers")).hasMessage("UNSAFE_ADDRESS");
		assertThatThrownBy(() -> adapter(true).fetch("file:///etc/passwd")).hasMessage("UNSAFE_ADDRESS");
		assertThat(requests).isEmpty();
	}

	@Test
	void redirectLoopsStop() {
		site.put("/loop", "302|/loop again");

		assertThatThrownBy(() -> adapter(true).fetch(base + "/loop")).hasMessage("TOO_MANY_REDIRECTS");
	}

	@Test
	void discoveryChecksLinkedBoardsAndFallsBackToThePageItself() {
		site.put("/careers", "200 <a href='https://boards.greenhouse.io/acme'>Openings</a>"
				+ "<a href='https://boards.greenhouse.io/missing'>Old</a>");
		site.put("/v1/boards/acme/jobs?content=true", "200 {\"jobs\":[{\"id\":1,\"title\":\"A\"},{\"id\":2,\"title\":\"B\"}]}");
		site.put("/own", "200 " + posting("Engineer", "E-1"));
		var fetcher = new WebPageFetcher(client, true);
		var discovery = new com.lumio.jobs.api.BoardDiscoveryService(fetcher, List.of(
				new GreenhouseAdapter(client, base), new CareersPageAdapter(fetcher, new JobPostingParser(mapper), NOW)));

		var linked = discovery.discover(base + "/careers");
		var own = discovery.discover(base + "/own");

		assertThat(linked.candidates()).extracting(c -> c.provider() + ":" + c.boardId() + ":" + c.postings())
				.containsExactly("GREENHOUSE:acme:2", "GREENHOUSE:missing:null");
		assertThat(linked.candidates().get(1).error()).isEqualTo("The page or board does not exist.");
		assertThat(linked.note()).isNull();
		assertThat(own.candidates()).singleElement().satisfies(c -> {
			assertThat(c.provider()).isEqualTo(JobSourceType.CAREERS_PAGE.name());
			assertThat(c.boardId()).isEqualTo(base + "/own");
			assertThat(c.postings()).isEqualTo(1);
		});
		assertThat(discovery.discover(base + "/nothing").note()).isNotNull();
	}

	@Test
	void aPageBuiltWithJavaScriptIsRenderedByTheWorkerAndStillObeysRobots() {
		site.put("/careers", "200 <div id='app'></div>");
		site.put("/render", "200 " + rendered(base + "/careers", posting("Platform Engineer", "P-1"), List.of()));
		var fetcher = new WebPageFetcher(client, new PageRenderer(mapper, base, "token-0123456789abcdef", 5000), true);
		var adapter = new CareersPageAdapter(fetcher, new JobPostingParser(mapper), NOW);

		assertThat(adapter.fetch(base + "/careers").listings()).extracting(JobListing::externalId).containsExactly("id:P-1");
		assertThat(requests).contains("/careers", "/render");

		// The browser ended on a page robots.txt closes: nothing from it is used.
		site.put("/robots.txt", "200 User-agent: *\nDisallow: /private");
		site.put("/render", "200 " + rendered(base + "/private/jobs", posting("Hidden", "H-1"), List.of()));
		var fresh = new WebPageFetcher(client, new PageRenderer(mapper, base, "token-0123456789abcdef", 5000), true);
		assertThatThrownBy(() -> new CareersPageAdapter(fresh, new JobPostingParser(mapper), NOW).fetch(base + "/careers"))
				.hasMessage("ROBOTS_DISALLOWED");
	}

	@Test
	void discoveryFindsABoardThatOnlyTheRenderedPageRequests() {
		site.put("/careers", "200 <div id='app'></div>");
		site.put("/render", "200 " + rendered(base + "/careers", "<div>Openings</div>",
				List.of("https://api.ashbyhq.com/posting-api/job-board/acme")));
		site.put("/posting-api/job-board/acme?includeCompensation=true", "200 {\"jobs\":[{\"id\":\"a\",\"title\":\"A\"}]}");
		var fetcher = new WebPageFetcher(client, new PageRenderer(mapper, base, "token-0123456789abcdef", 5000), true);
		var discovery = new com.lumio.jobs.api.BoardDiscoveryService(fetcher, List.of(new AshbyAdapter(client, base)));

		assertThat(discovery.discover(base + "/careers").candidates())
				.extracting(c -> c.provider() + ":" + c.boardId() + ":" + c.postings()).containsExactly("ASHBY:acme:1");
	}

	@Test
	void aWorkerErrorIsReportedWithItsFixedCode() {
		site.put("/careers", "200 <div id='app'></div>");
		site.put("/render", "502 {\"detail\":\"NAVIGATION_FAILED\"}");
		var fetcher = new WebPageFetcher(client, new PageRenderer(mapper, base, "token-0123456789abcdef", 5000), true);

		assertThatThrownBy(() -> new CareersPageAdapter(fetcher, new JobPostingParser(mapper), NOW).fetch(base + "/careers"))
				.hasMessage("RENDER_NAVIGATION_FAILED");
	}

	@Test
	void withoutTheSiteCrawlASiteWithTooManyJobLinksFails() {
		site.put("/careers", "200 " + jobLinks(30));

		assertThatThrownBy(() -> adapter(true).fetch(base + "/careers")).hasMessage("TOO_MANY_JOB_PAGES");
	}

	@Test
	void aSiteWithTooManyJobLinksIsCrawledAndOnlySameSitePagesRobotsAllowsAreKept() {
		site.put("/robots.txt", "200 User-agent: *\nDisallow: /private");
		site.put("/careers", "200 " + jobLinks(30));
		site.put("/crawl", "200 " + crawled(
				Map.of(base + "/jobs/1", posting("Backend Engineer", "C-1"),
						base + "/jobs/2", posting("Frontend Engineer", "C-2") + posting("Backend Engineer", "C-1"),
						"http://elsewhere.example/jobs/3", posting("Elsewhere", "X-3"),
						base + "/private/4", posting("Private", "X-4"))));

		var listings = crawlingAdapter().fetch(base + "/careers").listings();

		assertThat(listings).extracting(JobListing::externalId).containsExactlyInAnyOrder("id:C-1", "id:C-2");
		assertThat(requests).contains("/careers", "/crawl").noneMatch(path -> path.startsWith("/jobs/"));
	}

	@Test
	void aCareersPageWithNothingReadableIsCrawled() {
		site.put("/careers", "200 <div>Openings coming soon</div>");
		site.put("/crawl", "200 " + crawled(Map.of(base + "/careers/platform", posting("Platform Engineer", "P-9"))));

		assertThat(crawlingAdapter().fetch(base + "/careers").listings()).extracting(JobListing::externalId)
				.containsExactly("id:P-9");
	}

	@Test
	void aCrawlThatFindsNothingOrFailsIsReported() {
		site.put("/careers", "200 <div>Openings coming soon</div>");
		site.put("/crawl", "200 " + crawled(Map.of()));
		assertThatThrownBy(() -> crawlingAdapter().fetch(base + "/careers")).hasMessage("NO_STRUCTURED_JOBS");

		site.put("/crawl", "400 {\"detail\":\"UNSAFE_ADDRESS\"}");
		assertThatThrownBy(() -> crawlingAdapter().fetch(base + "/careers")).hasMessage("CRAWL_UNSAFE_ADDRESS");
	}

	@Test
	void aStartPageRobotsCloseIsNeverCrawled() {
		site.put("/robots.txt", "200 User-agent: *\nDisallow: /");
		var fetcher = crawlingFetcher();

		assertThatThrownBy(() -> fetcher.crawl(java.net.URI.create(base + "/careers"))).hasMessage("ROBOTS_DISALLOWED");
		assertThat(requests).doesNotContain("/crawl");
	}

	private WebPageFetcher crawlingFetcher() {
		var crawler = new SiteCrawler(mapper, base, "token-0123456789abcdef", true, 50, 10_000);
		return new WebPageFetcher(client, new PageRenderer(mapper, "", "", 5000), crawler, true);
	}

	private CareersPageAdapter crawlingAdapter() {
		return new CareersPageAdapter(crawlingFetcher(), new JobPostingParser(mapper), NOW);
	}

	private static String jobLinks(int count) {
		var html = new StringBuilder("<ul>");
		for (int i = 1; i <= count; i++) html.append("<li><a href=\"/jobs/").append(i).append("\">Role ").append(i).append("</a></li>");
		return html.append("</ul>").toString();
	}

	/** The worker's answer: each page with the JSON-LD blocks in its HTML. */
	private String crawled(Map<String, String> pages) {
		var body = mapper.createObjectNode().put("pagesCrawled", pages.size()).put("finishReason", "finished");
		var list = body.putArray("pages");
		pages.forEach((url, html) -> {
			var page = list.addObject().put("url", url);
			var blocks = page.putArray("jsonLd");
			var matcher = java.util.regex.Pattern.compile("<script type=\"application/ld\\+json\">(.*?)</script>").matcher(html);
			while (matcher.find()) blocks.add(matcher.group(1));
		});
		return body.toString();
	}

	private String rendered(String finalUrl, String html, List<String> requestUrls) {
		var body = mapper.createObjectNode().put("finalUrl", finalUrl).put("status", 200).put("html", html);
		requestUrls.forEach(body.putArray("requestUrls")::add);
		if (requestUrls.isEmpty()) body.putArray("requestUrls");
		return body.toString();
	}

	private CareersPageAdapter adapter(boolean allowPrivate) {
		return new CareersPageAdapter(new WebPageFetcher(client, allowPrivate), new JobPostingParser(mapper), NOW);
	}

	private static String posting(String title, String id) {
		return "<script type=\"application/ld+json\">{\"@type\":\"JobPosting\",\"title\":\"" + title
				+ "\",\"identifier\":\"" + id + "\"}</script>";
	}

}
