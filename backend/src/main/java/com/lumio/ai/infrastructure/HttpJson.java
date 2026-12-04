package com.lumio.ai.infrastructure;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** One bounded JSON POST. Errors carry a status code only, never a body or a key. */
final class HttpJson {

	private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

	private HttpJson() {
	}

	static JsonNode post(ObjectMapper mapper, String url, String headerName, String headerValue, JsonNode body) {
		HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
				.header("Content-Type", "application/json").header(headerName, headerValue)
				.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build();
		for (int attempt = 1; ; attempt++) {
			try {
				HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
				int status = response.statusCode();
				if (status >= 200 && status < 300) return mapper.readTree(response.body());
				// Retry once, only for a temporary server problem.
				if (status < 500 || attempt >= 2) throw new IllegalStateException("HTTP_" + status);
			}
			catch (IOException exception) {
				if (attempt >= 2) throw new IllegalStateException("CONNECTION_FAILED");
			}
			catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException("INTERRUPTED");
			}
		}
	}
}
