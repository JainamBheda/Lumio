package com.lumio.jobs.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
		URI uri = URI.create(url);
		HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
				.header("Accept", "application/json").header("User-Agent", USER_AGENT).GET().build();
		int rateLimited = 0;
		String failure = "FETCH_FAILED";
		for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
			pause(uri.getAuthority(), 0);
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

	/** A text reply that is not followed: redirects are returned so the caller can check each hop. */
	public record TextResponse(int status, String location, String contentType, String body, int rateLimitResponses) { }

	/**
	 * Fetches a web page or robots.txt. Retries 429, 5xx and connection failures like
	 * {@link #get}, returns every other status, and spaces requests to one host by at
	 * least {@code minIntervalMillis} or the configured interval, whichever is longer.
	 */
	public TextResponse fetchText(URI uri, String accept, int maxBytes, long minIntervalMillis) {
		HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
				.header("Accept", accept).header("User-Agent", USER_AGENT).GET().build();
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
						byte[] bytes = stream.readNBytes(maxBytes + 1);
						if (bytes.length > maxBytes) throw new ProviderException("Invalid provider response: too large", rateLimited);
						return new TextResponse(status, response.headers().firstValue("Location").orElse(null),
								response.headers().firstValue("Content-Type").orElse(""),
								new String(bytes, java.nio.charset.StandardCharsets.UTF_8), rateLimited);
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
