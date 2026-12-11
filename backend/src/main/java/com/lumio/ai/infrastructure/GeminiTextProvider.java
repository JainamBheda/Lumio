package com.lumio.ai.infrastructure;

import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.ai.api.TextProvider;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Google's Gemini generateContent API. */
@Component
public class GeminiTextProvider implements TextProvider {

	private final ObjectMapper mapper;
	private final String url;
	private final String apiKey;
	private final String model;
	private final boolean reviewed;

	public GeminiTextProvider(ObjectMapper mapper,
			@Value("${lumio.ai.gemini-url:https://generativelanguage.googleapis.com/v1beta/models/}") String url,
			@Value("${lumio.ai.gemini-api-key:}") String apiKey,
			@Value("${lumio.ai.gemini-model:gemini-3.8-flash}") String model,
			@Value("${lumio.ai.data-terms-reviewed:false}") boolean dataTermsReviewed,
			@Value("${lumio.ai.privacy-reviewed:false}") boolean privacyReviewed) {
		this.mapper = mapper;
		this.url = url;
		this.apiKey = apiKey.strip();
		this.model = model;
		this.reviewed = dataTermsReviewed && privacyReviewed;
	}

	@Override
	public String id() {
		return "gemini";
	}

	@Override
	public String displayName() {
		return "Google Gemini";
	}

	@Override
	public String model() {
		return model;
	}

	@Override
	public boolean ready() {
		return !apiKey.isEmpty() && reviewed;
	}

	@Override
	public Completion complete(String systemPrompt, String userPrompt, int maxOutputTokens) {
		var body = request(systemPrompt, userPrompt, maxOutputTokens);
		((tools.jackson.databind.node.ObjectNode) body.get("generationConfig")).put("responseMimeType", "application/json");
		JsonNode root = HttpJson.post(mapper, url + model + ":generateContent", "x-goog-api-key", apiKey, body);
		StringBuilder text = new StringBuilder();
		root.path("candidates").path(0).path("content").path("parts")
				.forEach(part -> text.append(part.path("text").asString("")));
		JsonNode usage = root.path("usageMetadata");
		return new Completion(text.toString(), usage.path("promptTokenCount").asInt(0), outputTokens(usage),
				usage.path("cachedContentTokenCount").asInt(0));
	}

	/** Server-sent events; each chunk carries the usage so far, so the last one counts. */
	@Override
	public Completion stream(String systemPrompt, String userPrompt, int maxOutputTokens, Consumer<String> delta) {
		var body = request(systemPrompt, userPrompt, maxOutputTokens);
		StringBuilder text = new StringBuilder();
		int[] tokens = new int[3];
		HttpJson.stream(mapper, url + model + ":streamGenerateContent?alt=sse", "x-goog-api-key", apiKey, body, chunk -> {
			chunk.path("candidates").path(0).path("content").path("parts").forEach(part -> {
				// Thought summaries are not part of the reply.
				if (part.path("thought").asBoolean(false)) return;
				String piece = part.path("text").asString("");
				if (!piece.isEmpty()) {
					text.append(piece);
					delta.accept(piece);
				}
			});
			JsonNode usage = chunk.path("usageMetadata");
			if (usage.isObject()) {
				tokens[0] = usage.path("promptTokenCount").asInt(tokens[0]);
				tokens[1] = Math.max(tokens[1], outputTokens(usage));
				tokens[2] = usage.path("cachedContentTokenCount").asInt(tokens[2]);
			}
		});
		return new Completion(text.toString(), tokens[0], tokens[1], tokens[2]);
	}

	private tools.jackson.databind.node.ObjectNode request(String systemPrompt, String userPrompt, int maxOutputTokens) {
		var body = mapper.createObjectNode();
		body.putObject("systemInstruction").putArray("parts").addObject().put("text", systemPrompt);
		body.putArray("contents").addObject().put("role", "user").putArray("parts").addObject().put("text", userPrompt);
		body.putObject("generationConfig").put("temperature", 0.2).put("maxOutputTokens", maxOutputTokens);
		return body;
	}

	private static int outputTokens(JsonNode usage) {
		return usage.path("candidatesTokenCount").asInt(0) + usage.path("thoughtsTokenCount").asInt(0);
	}
}
