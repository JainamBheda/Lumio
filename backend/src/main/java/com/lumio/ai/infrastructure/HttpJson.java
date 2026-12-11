package com.lumio.ai.infrastructure;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.stream.Stream;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** One bounded JSON POST. Errors carry a status code only, never a body or a key. */
final class HttpJson {

	private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

	private HttpJson() {
	}

	static JsonNode post(ObjectMapper mapper, String url, String headerName, String headerValue, JsonNode body) {
		HttpRequest request = request(mapper, url, headerName, headerValue, body, Duration.ofSeconds(30), "application/json");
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

	/**
	 * A POST answered with server-sent events: each {@code data:} line's JSON goes to {@code event} as it arrives,
	 * until {@code [DONE]} or the end of the stream. Not retried: part of the reply may already have been shown.
	 */
	static void stream(ObjectMapper mapper, String url, String headerName, String headerValue, JsonNode body,
			Consumer<JsonNode> event) {
		HttpRequest request = request(mapper, url, headerName, headerValue, body, Duration.ofSeconds(90), "text/event-stream");
		try {
			HttpResponse<Stream<String>> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofLines());
			try (Stream<String> lines = response.body()) {
				if (response.statusCode() < 200 || response.statusCode() >= 300) {
					throw new IllegalStateException("HTTP_" + response.statusCode());
				}
				for (String line : (Iterable<String>) lines::iterator) {
					if (!line.startsWith("data:")) continue;
					String data = line.substring(5).strip();
					if (data.isEmpty()) continue;
					if (data.equals("[DONE]")) break;
					event.accept(mapper.readTree(data));
				}
			}
		}
		catch (IOException exception) {
			throw new IllegalStateException("CONNECTION_FAILED");
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("INTERRUPTED");
		}
	}

	private static HttpRequest request(ObjectMapper mapper, String url, String headerName, String headerValue, JsonNode body,
			Duration timeout, String accept) {
		return HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
				.header("Content-Type", "application/json").header("Accept", accept).header(headerName, headerValue)
				.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build();
	}
}
