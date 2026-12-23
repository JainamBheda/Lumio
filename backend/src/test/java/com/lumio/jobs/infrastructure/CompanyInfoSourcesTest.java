package com.lumio.jobs.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/** Employer logos from their own sites, Wikidata facts by official website, and the Common Crawl index reader. */
class CompanyInfoSourcesTest {

	private static final byte[] PNG = bytes(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R');
	private static final byte[] ICO = bytes(0, 0, 1, 0, 1, 0, 16, 16, 0, 0, 1, 0, 32, 0);

	private final JsonMapper mapper = new JsonMapper();
	private final ProviderClient client = new ProviderClient(mapper, 0, 0);
	private final Map<String, Object[]> site = new ConcurrentHashMap<>();
	private final List<String> requests = new CopyOnWriteArrayList<>();
	private HttpServer server;

	@AfterEach
	void stop() {
		if (server != null) server.stop(0);
	}

	@Test
	void imageTypesAreTakenFromTheBytesAndSvgOrHtmlIsNeverAccepted() {
		assertThat(CompanyLogoReader.type(PNG)).isEqualTo("image/png");
		assertThat(CompanyLogoReader.type(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0x10, 'J', 'F', 'I', 'F', 0, 1))).isEqualTo("image/jpeg");
		assertThat(CompanyLogoReader.type("GIF89a......".getBytes(StandardCharsets.US_ASCII))).isEqualTo("image/gif");
		assertThat(CompanyLogoReader.type("RIFF....WEBPVP8 ".getBytes(StandardCharsets.US_ASCII))).isEqualTo("image/webp");
		assertThat(CompanyLogoReader.type(ICO)).isEqualTo("image/x-icon");
		assertThat(CompanyLogoReader.type("<svg xmlns='http://www.w3.org/2000/svg'><script/></svg>".getBytes(StandardCharsets.UTF_8))).isNull();
		assertThat(CompanyLogoReader.type("<!doctype html><html></html>".getBytes(StandardCharsets.UTF_8))).isNull();
		assertThat(CompanyLogoReader.type(new byte[4])).isNull();
	}

	@Test
	void declaredIconsPreferTouchIconsThenSizeAndStayOnTheEmployersDomain() {
		String html = """
				<link rel="icon" href="/favicon-16.png" sizes="16x16">
				<link rel="icon" type="image/png" href="https://cdn.acme.com/icon-64.png" sizes="64x64">
				<link rel="apple-touch-icon" href="/apple-touch-icon.png">
				<link rel="icon" href="/logo.svg">
				<link rel="mask-icon" href="/mask.png">
				<link rel="icon" href="https://tracker.example/pixel.png" sizes="512x512">
				<link rel="stylesheet" href="/site.css">
				""";

		assertThat(CompanyLogoReader.declared(html, URI.create("https://www.acme.com/"), "acme.com")).containsExactly(
				URI.create("https://www.acme.com/apple-touch-icon.png"), URI.create("https://cdn.acme.com/icon-64.png"),
				URI.create("https://www.acme.com/favicon-16.png"));
	}

	@Test
	void theLogoComesFromTheHomePagesIconAndOffSiteRedirectsAreRefused() {
		String origin = start();
		site.put("/", new Object[] { 200, "text/html", "<link rel='icon' href='/away.png' sizes='64x64'><link rel='icon' href='/icon.png' sizes='32x32'>" });
		site.put("/away.png", new Object[] { 302, "https://elsewhere.example/icon.png", "" });
		site.put("/icon.png", new Object[] { 200, "image/png", PNG });
		var reader = new CompanyLogoReader(new WebPageFetcher(client, true));

		var logo = reader.read("127.0.0.1", URI.create(origin + "/"));

		assertThat(logo).hasValueSatisfying(found -> {
			assertThat(found.contentType()).isEqualTo("image/png");
			assertThat(found.bytes()).isEqualTo(PNG);
			assertThat(found.sha256()).hasSize(64);
			assertThat(found.sourceUrl()).isEqualTo(origin + "/icon.png");
		});
		// The larger icon redirected off the employer's site, so it was dropped before anything was read from there.
		assertThat(requests).contains("/away.png").doesNotContain("/favicon.ico");
	}

	@Test
	void anImageThatIsReallySvgOrHtmlIsNotKept() {
		String origin = start();
		site.put("/", new Object[] { 200, "text/html", "<p>No icons declared.</p>" });
		site.put("/favicon.ico", new Object[] { 200, "image/x-icon", "<svg><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8) });

		assertThat(new CompanyLogoReader(new WebPageFetcher(client, true)).read("127.0.0.1", URI.create(origin + "/"))).isEmpty();
		assertThat(requests).contains("/favicon.ico");
		assertThat(new CompanyLogoReader(new WebPageFetcher(client, true)).read("not a domain")).isEmpty();
	}

	@Test
	void wikidataIsAskedOnlyForTheExactOfficialWebsite() {
		String query = WikidataClient.query("acme.com");

		assertThat(query).contains("<https://acme.com>", "<https://www.acme.com/>", "<http://acme.com/>", "wdt:P856 ?site")
				.doesNotContain("CONTAINS", "REGEX", "rdfs:label ?");
	}

	@Test
	void oneWikidataItemGivesItsSingleClearValuesAndTheLatestEmployeeCount() {
		var lookup = WikidataClient.read(mapper.readTree("""
				{"results":{"bindings":[
				 {"item":{"value":"http://www.wikidata.org/entity/Q123"},"hqLabel":{"value":"Bengaluru"},"countryLabel":{"value":"India"},
				  "employees":{"value":"1200"},"when":{"value":"2023-03-31T00:00:00Z"}},
				 {"item":{"value":"http://www.wikidata.org/entity/Q123"},"hqLabel":{"value":"Bengaluru"},"countryLabel":{"value":"India"},
				  "employees":{"value":"+1500"},"when":{"value":"2025-03-31T00:00:00Z"}}]}}"""));

		assertThat(lookup.status()).isEqualTo(WikidataClient.Status.MATCHED);
		assertThat(lookup.facts().wikidataId()).isEqualTo("Q123");
		assertThat(lookup.facts().hqLocation()).isEqualTo("Bengaluru");
		assertThat(lookup.facts().hqCountry()).isEqualTo("India");
		assertThat(lookup.facts().employees()).isEqualTo(1500);
		assertThat(lookup.facts().employeesAsOf()).isEqualTo(LocalDate.of(2025, 3, 31));
	}

	@Test
	void severalItemsOrUnclearValuesGiveNothingRatherThanAGuess() {
		var ambiguous = WikidataClient.read(mapper.readTree("""
				{"results":{"bindings":[{"item":{"value":"http://www.wikidata.org/entity/Q1"}},
				 {"item":{"value":"http://www.wikidata.org/entity/Q2"}}]}}"""));
		var unclear = WikidataClient.read(mapper.readTree("""
				{"results":{"bindings":[
				 {"item":{"value":"http://www.wikidata.org/entity/Q9"},"hqLabel":{"value":"Q55555"},"employees":{"value":"10"}},
				 {"item":{"value":"http://www.wikidata.org/entity/Q9"},"countryLabel":{"value":"India"},"employees":{"value":"20"}},
				 {"item":{"value":"http://www.wikidata.org/entity/Q9"},"countryLabel":{"value":"Singapore"}}]}}"""));
		var none = WikidataClient.read(mapper.readTree("{\"results\":{\"bindings\":[]}}"));

		assertThat(ambiguous.status()).isEqualTo(WikidataClient.Status.AMBIGUOUS);
		assertThat(ambiguous.facts()).isNull();
		assertThat(unclear.status()).isEqualTo(WikidataClient.Status.MATCHED);
		// A label that is only an item id, two countries and two undated counts are all left out.
		assertThat(unclear.facts().hqLocation()).isNull();
		assertThat(unclear.facts().hqCountry()).isNull();
		assertThat(unclear.facts().employees()).isNull();
		assertThat(none.status()).isEqualTo(WikidataClient.Status.NONE);
		assertThatThrownBy(() -> WikidataClient.read(mapper.readTree("{}"))).isInstanceOf(ProviderException.class);
	}

	@Test
	void wikidataIsNotQueriedWithoutTheOperatorsContact() {
		var off = new WikidataClient(client, "http://127.0.0.1:9/sparql", "LumioCompanyInfo/1.0", " ");

		assertThat(off.usable()).isFalse();
		assertThatThrownBy(() -> off.lookup("acme.com")).isInstanceOf(IllegalStateException.class);
		assertThat(new WikidataClient(client, "http://127.0.0.1:9/sparql", "LumioCompanyInfo/1.0", "https://lumio.example/contact")
				.usable()).isTrue();
	}

	@Test
	void commonCrawlReadsTheNewestCrawlAndKeepsOnlyCapturedPages() {
		String origin = start();
		site.put("/collinfo.json", new Object[] { 200, "application/json",
				"[{\"id\":\"CC-MAIN-2026-47\",\"cdx-api\":\"" + origin + "/CC-MAIN-2026-47-index\"},{\"id\":\"CC-MAIN-2026-43\"}]" });
		site.put("/CC-MAIN-2026-47-index", new Object[] { 200, "application/json", """
				{"url":"https://jobs.lever.co/acme","status":"200"}
				{"url":"https://jobs.lever.co/gone","status":"404"}
				not json
				{"url":"https://jobs.lever.co/beta/123","status":"200"}
				""" });
		var index = new CommonCrawlIndex(client, mapper, origin, 0);

		var crawl = index.recent(1).getFirst();
		var urls = index.urls(crawl, "jobs.lever.co/*", 50);

		assertThat(crawl.id()).isEqualTo("CC-MAIN-2026-47");
		assertThat(urls).containsExactly("https://jobs.lever.co/acme", "https://jobs.lever.co/beta/123");
		assertThat(requests).anyMatch(path -> path.contains("url=jobs.lever.co%2F*") && path.contains("limit=50"));
	}

	@Test
	void aCrawlListPointingAtAnotherServerIsRefused() {
		String origin = start();
		site.put("/collinfo.json", new Object[] { 200, "application/json",
				"[{\"id\":\"CC-MAIN-2026-47\",\"cdx-api\":\"https://evil.example/CC-MAIN-2026-47-index\"}]" });

		assertThatThrownBy(() -> new CommonCrawlIndex(client, mapper, origin, 0).recent(3)).hasMessage("Invalid provider response");
	}

	/** Serves {@code site}: each entry is status, content type (or redirect target) and a body (String or bytes). */
	private String start() {
		try {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			server.createContext("/", exchange -> {
				String target = exchange.getRequestURI().toString();
				requests.add(target);
				Object[] reply = site.get(exchange.getRequestURI().getPath());
				if (reply == null) reply = new Object[] { 404, "text/plain", "missing" };
				int status = (Integer) reply[0];
				byte[] body = reply[2] instanceof byte[] raw ? raw : ((String) reply[2]).getBytes(StandardCharsets.UTF_8);
				if (status >= 300 && status < 400) exchange.getResponseHeaders().add("Location", (String) reply[1]);
				else exchange.getResponseHeaders().add("Content-Type", (String) reply[1]);
				exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
				try (var out = exchange.getResponseBody()) {
					out.write(body);
				}
			});
			server.start();
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}
		catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private static byte[] bytes(int... values) {
		byte[] result = new byte[values.length];
		for (int i = 0; i < values.length; i++) result[i] = (byte) values[i];
		return result;
	}
}
