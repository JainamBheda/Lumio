package com.lumio.gmail.infrastructure;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.lumio.auth.api.GoogleOidcProperties;
import com.lumio.gmail.api.GmailProperties;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Google's token, revocation and Gmail send endpoints. Nothing here logs or returns a token, a code or Google's reply
 * text: failures carry an HTTP status and, for token errors, Google's short error code.
 */
@Component
public class GoogleClient {

	private static final Logger log = LoggerFactory.getLogger(GoogleClient.class);
	private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
			.followRedirects(HttpClient.Redirect.NEVER).build();

	/** A token endpoint reply. {@code refreshToken} and {@code idToken} are only in a code exchange. */
	public record Tokens(String accessToken, long expiresIn, String refreshToken, String scope, String idToken) { }

	/** A token request Google refused ({@code error} is e.g. invalid_grant) or that failed in transit. */
	public static final class TokenFailure extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final String error;

		TokenFailure(String error) {
			super(error, null, false, false);
			this.error = error;
		}

		public String error() {
			return error;
		}

		public boolean invalidGrant() {
			return "invalid_grant".equals(error);
		}
	}

	/**
	 * Gmail's answer to a send. {@code status} is the HTTP status, {@link #NOT_CONNECTED} when no connection was made
	 * (nothing was sent) or {@link #NO_ANSWER} when the request may have reached Gmail but no answer came back.
	 */
	public record SendReply(int status, String messageId, String threadId, String reason) {

		public static final int NOT_CONNECTED = -1;
		public static final int NO_ANSWER = -2;
	}

	private final GmailProperties gmail;
	private final GoogleOidcProperties google;
	private final ObjectMapper mapper;

	public GoogleClient(GmailProperties gmail, GoogleOidcProperties google, ObjectMapper mapper) {
		this.gmail = gmail;
		this.google = google;
		this.mapper = mapper;
	}

	public Tokens exchange(String code, String verifier) {
		Map<String, String> form = new LinkedHashMap<>();
		form.put("code", code);
		form.put("client_id", google.clientId());
		form.put("client_secret", google.clientSecret());
		form.put("redirect_uri", gmail.redirectUri());
		form.put("grant_type", "authorization_code");
		form.put("code_verifier", verifier);
		return tokens(form);
	}

	public Tokens refresh(String refreshToken) {
		Map<String, String> form = new LinkedHashMap<>();
		form.put("client_id", google.clientId());
		form.put("client_secret", google.clientSecret());
		form.put("refresh_token", refreshToken);
		form.put("grant_type", "refresh_token");
		return tokens(form);
	}

	/** Revokes a grant at Google (a refresh token revokes the whole grant). Best effort: false when it failed. */
	public boolean revoke(String token) {
		try {
			HttpResponse<String> response = CLIENT.send(form(gmail.revokeUri(), Map.of("token", token)),
					HttpResponse.BodyHandlers.ofString());
			// 400 means the token is already invalid, which is the outcome wanted.
			boolean done = response.statusCode() == 200 || response.statusCode() == 400;
			if (!done) log.warn("Google token revocation answered HTTP {}", response.statusCode());
			return done;
		}
		catch (IOException exception) {
			log.warn("Google token revocation failed ({})", exception.getClass().getSimpleName());
			return false;
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	/**
	 * Sends one finished RFC 5322 message through Gmail, in the thread given (null starts a new one). Never retried
	 * here: a retry could send it twice.
	 */
	public SendReply send(String accessToken, byte[] message, String threadId) {
		String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(message);
		String body = mapper.writeValueAsString(threadId == null ? Map.of("raw", raw) : Map.of("raw", raw, "threadId", threadId));
		HttpRequest request = HttpRequest.newBuilder(URI.create(gmail.sendUri())).timeout(Duration.ofSeconds(30))
				.header("Authorization", "Bearer " + accessToken).header("Content-Type", "application/json")
				.header("Accept", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
		HttpResponse<String> response;
		try {
			response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
		}
		catch (HttpConnectTimeoutException | ConnectException exception) {
			return new SendReply(SendReply.NOT_CONNECTED, null, null, null);
		}
		catch (IOException exception) {
			if (exception.getCause() instanceof ConnectException) return new SendReply(SendReply.NOT_CONNECTED, null, null, null);
			return new SendReply(SendReply.NO_ANSWER, null, null, null);
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			return new SendReply(SendReply.NO_ANSWER, null, null, null);
		}
		JsonNode json = json(response.body());
		if (response.statusCode() >= 200 && response.statusCode() < 300) {
			return new SendReply(response.statusCode(), text(json.path("id"), 64), text(json.path("threadId"), 64), null);
		}
		JsonNode error = json.path("error");
		String reason = text(error.path("errors").path(0).path("reason"), 60);
		if (reason == null) reason = text(error.path("status"), 60);
		return new SendReply(response.statusCode(), null, null, reason);
	}

	private Tokens tokens(Map<String, String> form) {
		HttpResponse<String> response;
		try {
			response = CLIENT.send(form(gmail.tokenUri(), form), HttpResponse.BodyHandlers.ofString());
		}
		catch (IOException exception) {
			throw new TokenFailure("connection_failed");
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new TokenFailure("interrupted");
		}
		JsonNode json = json(response.body());
		if (response.statusCode() != 200) {
			String error = text(json.path("error"), 40);
			throw new TokenFailure(error == null ? "http_" + response.statusCode() : error);
		}
		String access = text(json.path("access_token"), 4096);
		if (access == null) throw new TokenFailure("no_access_token");
		return new Tokens(access, json.path("expires_in").asLong(3600), text(json.path("refresh_token"), 4096),
				text(json.path("scope"), 2000), text(json.path("id_token"), 8192));
	}

	private JsonNode json(String body) {
		try {
			return body == null || body.isBlank() ? mapper.createObjectNode() : mapper.readTree(body);
		}
		catch (RuntimeException exception) {
			return mapper.createObjectNode();
		}
	}

	private static HttpRequest form(String url, Map<String, String> form) {
		String body = form.entrySet().stream()
				.map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
				.collect(Collectors.joining("&"));
		return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
				.header("Content-Type", "application/x-www-form-urlencoded").header("Accept", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body)).build();
	}

	private static String text(JsonNode node, int max) {
		if (node == null || !node.isTextual()) return null;
		String value = node.asString().strip();
		return value.isEmpty() || value.length() > max ? null : value;
	}
}
