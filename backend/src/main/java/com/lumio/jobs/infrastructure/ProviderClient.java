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
				.header("Accept", "application/json").header("User-Agent", "LumioJobDiscovery/1.0").GET().build();
		int rateLimited = 0;
		String failure = "FETCH_FAILED";
		for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
			pause(uri.getAuthority());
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

	private synchronized void pause(String host) {
		long wait = nextRequestAt.getOrDefault(host, 0L) - System.currentTimeMillis();
		if (wait > 0) sleep(wait);
		nextRequestAt.put(host, System.currentTimeMillis() + minIntervalMillis);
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
