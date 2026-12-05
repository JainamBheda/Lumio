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
 * Client for the optional Playwright worker in {@code crawler/}, which renders
 * pages that build their content with JavaScript. Off unless {@code lumio.crawler.url}
 * is set. The worker only renders: robots.txt, address checks and spacing are
 * decided here, by {@link WebPageFetcher}, before and after each render.
 */
@Component
public class PageRenderer {

	private static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private final ObjectMapper mapper;
	private final String baseUrl;
	private final String token;
	private final int timeoutMillis;

	public PageRenderer(ObjectMapper mapper, @Value("${lumio.crawler.url:}") String baseUrl,
			@Value("${lumio.crawler.token:}") String token,
			@Value("${lumio.crawler.timeout-ms:30000}") int timeoutMillis) {
		this.mapper = mapper;
		this.baseUrl = baseUrl == null ? "" : baseUrl.strip().replaceAll("/+$", "");
		this.token = token == null ? "" : token;
		this.timeoutMillis = Math.clamp(timeoutMillis, 1000, 60_000);
	}

	public boolean enabled() {
		return !baseUrl.isEmpty();
	}

	/** What the browser ended on, its HTML and every request the page made (for finding embedded job boards). */
	public record Rendered(URI finalUri, int status, String html, List<String> requestUrls) { }

	public Rendered render(URI page) {
		if (!enabled()) throw new ProviderException("RENDERER_DISABLED", 0);
		try {
			String body = mapper.writeValueAsString(Map.of("url", page.toString(), "timeoutMs", timeoutMillis));
			HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/render"))
					.timeout(Duration.ofMillis(timeoutMillis + 15_000L))
					.header("Content-Type", "application/json").header("X-Crawler-Token", token)
					.POST(HttpRequest.BodyPublishers.ofString(body)).build();
			HttpResponse<java.io.InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
			byte[] bytes;
			try (var stream = response.body()) {
				bytes = stream.readNBytes(MAX_RESPONSE_BYTES + 1);
			}
			if (bytes.length > MAX_RESPONSE_BYTES) throw new ProviderException("RENDER_TOO_LARGE", 0);
			JsonNode json = mapper.readTree(bytes);
			if (response.statusCode() != 200) {
				// The worker answers with a fixed code such as NAVIGATION_FAILED or UNSAFE_ADDRESS.
				String code = json.path("detail").isString() ? json.path("detail").asString("") : "";
				throw new ProviderException("RENDER_" + (code.matches("[A-Z_]{1,40}") ? code : "HTTP_" + response.statusCode()), 0);
			}
			List<String> requests = new ArrayList<>();
			json.path("requestUrls").forEach(url -> requests.add(url.asString("")));
			return new Rendered(URI.create(json.path("finalUrl").asString("")), json.path("status").asInt(0),
					json.path("html").asString(""), requests);
		}
		catch (IOException | IllegalArgumentException | tools.jackson.core.JacksonException exception) {
			throw new ProviderException("RENDERER_UNAVAILABLE", 0);
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new ProviderException("INTERRUPTED", 0);
		}
	}
}
