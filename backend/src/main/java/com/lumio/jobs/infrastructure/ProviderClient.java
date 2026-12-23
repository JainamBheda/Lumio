package com.lumio.jobs.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Bounded HTTP access to public job board APIs: spacing, timeouts, retries and a size limit. */
@Component
public class ProviderClient {

	private static final int ATTEMPTS = 3;
	private static final int MAX_BYTES = 40 * 1024 * 1024;
	/** The product token robots.txt groups are matched against. */
	public static final String AGENT_TOKEN = "LumioJobDiscovery";
	private static final String USER_AGENT = AGENT_TOKEN + "/1.0";

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
	private final Map<String, Long> nextRequestAt = new ConcurrentHashMap<>();
	private final ObjectMapper mapper;
	private final long minIntervalMillis;
	private final long backoffMillis;

	public ProviderClient(ObjectMapper mapper,
			@Value("${lumio.jobs.min-request-interval-ms:1000}") long minIntervalMillis,
			@Value("${lumio.jobs.retry-backoff-ms:2000}") long backoffMillis) {
		this.mapper = mapper;
		this.minIntervalMillis = Math.max(0, minIntervalMillis);
		this.backoffMillis = Math.max(0, backoffMillis);
	}

	/** Parsed JSON plus how many times the provider asked us to slow down on the way. */
	public record Response(JsonNode body, int rateLimitResponses) { }

	public Response get(String url) {
		return get(url, Map.of());
	}

	/** A GET with extra headers, which replace the defaults of the same name (Accept, User-Agent). */
	public Response get(String url, Map<String, String> headers) {
		return json(request(URI.create(url), "application/json", headers).GET().build(), 0);
	}

	/**
	 * A POST of a JSON body, for search APIs that take their query that way. Retried like {@link #get}, so it must
	 * only be used where repeating the request changes nothing.
	 */
	public Response post(String url, String jsonBody) {
		return json(request(URI.create(url), "application/json", Map.of()).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8)).build(), 0);
	}

	/** A text reply that is not followed: redirects are returned so the caller can check each hop. */
	public record TextResponse(int status, String location, String contentType, String body, int rateLimitResponses) { }

	/** A reply's raw bytes, for images. Redirects are returned, not followed. */
	public record BytesResponse(int status, String location, String contentType, byte[] body, int rateLimitResponses) { }

	/**
	 * Fetches a web page or robots.txt. Retries 429, 5xx and connection failures like
	 * {@link #get}, returns every other status, and spaces requests to one host by at
	 * least {@code minIntervalMillis} or the configured interval, whichever is longer.
	 */
	public TextResponse fetchText(URI uri, String accept, int maxBytes, long minIntervalMillis) {
		BytesResponse response = fetchBytes(uri, accept, maxBytes, minIntervalMillis);
		return new TextResponse(response.status(), response.location(), response.contentType(),
				new String(response.body(), StandardCharsets.UTF_8), response.rateLimitResponses());
	}

	/** Like {@link #fetchText}, without decoding the body. */
	public BytesResponse fetchBytes(URI uri, String accept, int maxBytes, long minIntervalMillis) {
		HttpRequest request = request(uri, accept, Map.of("Accept-Encoding", "gzip")).GET().build();
		int rateLimited = 0;
		String failure = "FETCH_FAILED";
		for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
			pause(uri.getAuthority(), minIntervalMillis);
			try {
				HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
				try (InputStream stream = response.body()) {
					int status = response.statusCode();
					if (status == 429) rateLimited++;
					if (status != 429 && status < 500) {
						// The limit is on what a page unpacks to, so a small compressed reply can't grow past it.
						boolean packed = "gzip".equalsIgnoreCase(response.headers().firstValue("Content-Encoding").orElse(""));
						byte[] bytes = packed ? unpack(stream, maxBytes + 1) : stream.readNBytes(maxBytes + 1);
						if (bytes.length > maxBytes) throw new ProviderException("Invalid provider response: too large", rateLimited);
						return new BytesResponse(status, response.headers().firstValue("Location").orElse(null),
								response.headers().firstValue("Content-Type").orElse(""), bytes, rateLimited);
					}
					failure = "HTTP_" + status;
				}
			}
			catch (IOException exception) {
				failure = "CONNECTION_FAILED";
			}
			catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new ProviderException("INTERRUPTED", rateLimited);
			}
			if (attempt < ATTEMPTS) sleep(backoffMillis * attempt);
		}
		throw new ProviderException(failure, rateLimited);
	}

	/** An empty body (a redirect, say) has no gzip header to read. */
	private static byte[] unpack(InputStream stream, int limit) throws IOException {
		var buffered = new java.io.BufferedInputStream(stream);
		buffered.mark(1);
		if (buffered.read() < 0) return new byte[0];
		buffered.reset();
		try (var unpacked = new java.util.zip.GZIPInputStream(buffered)) {
			return unpacked.readNBytes(limit);
		}
	}

	private HttpRequest.Builder request(URI uri, String accept, Map<String, String> headers) {
		HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30));
		builder.header("Accept", headers.getOrDefault("Accept", accept));
		builder.header("User-Agent", headers.getOrDefault("User-Agent", USER_AGENT));
		headers.forEach((name, value) -> {
			if (!name.equalsIgnoreCase("Accept") && !name.equalsIgnoreCase("User-Agent")) builder.header(name, value);
		});
		return builder;
	}

	private Response json(HttpRequest request, long hostIntervalMillis) {
		int rateLimited = 0;
		String failure = "FETCH_FAILED";
		for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
			pause(request.uri().getAuthority(), hostIntervalMillis);
			try {
				HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
				try (InputStream stream = response.body()) {
					int status = response.statusCode();
					if (status >= 200 && status < 300) return new Response(parse(stream, rateLimited), rateLimited);
					if (status == 429) rateLimited++;
					failure = "HTTP_" + status;
					// Other client errors will not change on a retry.
					if (status != 429 && status < 500) break;
				}
			}
			catch (IOException exception) {
				failure = "CONNECTION_FAILED";
			}
			catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new ProviderException("INTERRUPTED", rateLimited);
			}
			if (attempt < ATTEMPTS) sleep(backoffMillis * attempt);
		}
		throw new ProviderException(failure, rateLimited);
	}

	private JsonNode parse(InputStream stream, int rateLimited) throws IOException {
		byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
		if (bytes.length > MAX_BYTES) throw new ProviderException("Invalid provider response: too large", rateLimited);
		try {
			return mapper.readTree(bytes);
		}
		catch (RuntimeException exception) {
			throw new ProviderException("Invalid provider response", rateLimited);
		}
	}

	/** Waits for a host's next request slot when something other than this client makes the request. */
	public void waitForSlot(String host, long hostIntervalMillis) {
		pause(host, hostIntervalMillis);
	}

	/** Reserves the host's next slot, then waits outside the lock so other hosts are not held up. */
	private void pause(String host, long hostIntervalMillis) {
		long wait;
		synchronized (nextRequestAt) {
			long now = System.currentTimeMillis();
			long slot = Math.max(now, nextRequestAt.getOrDefault(host, 0L));
			nextRequestAt.put(host, slot + Math.max(minIntervalMillis, hostIntervalMillis));
			wait = slot - now;
		}
		sleep(wait);
	}

	private static void sleep(long millis) {
		if (millis <= 0) return;
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
	}
}
