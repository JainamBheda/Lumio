package com.lumio.ai.infrastructure;

import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.lumio.ai.api.TextProvider;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Groq's OpenAI-compatible chat completions API. */
@Component
public class GroqTextProvider implements TextProvider {

	private final ObjectMapper mapper;
	private final String url;
	private final String apiKey;
	private final String model;
	private final boolean reviewed;

	public GroqTextProvider(ObjectMapper mapper,
			@Value("${lumio.ai.groq-url:https://api.groq.com/openai/v1/chat/completions}") String url,
			@Value("${lumio.ai.groq-api-key:}") String apiKey,
			@Value("${lumio.ai.groq-model:openai/gpt-oss-120b}") String model,
			@Value("${lumio.ai.groq-data-terms-reviewed:false}") boolean dataTermsReviewed,
			@Value("${lumio.ai.groq-privacy-reviewed:false}") boolean privacyReviewed) {
		this.mapper = mapper;
		this.url = url;
		this.apiKey = apiKey.strip();
		this.model = model;
		this.reviewed = dataTermsReviewed && privacyReviewed;
	}

	@Override
	public String id() {
		return "groq";
	}

	@Override
	public String displayName() {
		return "Groq";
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
		body.putObject("response_format").put("type", "json_object");
		JsonNode root = HttpJson.post(mapper, url, "Authorization", "Bearer " + apiKey, body);
		JsonNode usage = root.path("usage");
		return new Completion(root.path("choices").path(0).path("message").path("content").asString(""),
				usage.path("prompt_tokens").asInt(0), usage.path("completion_tokens").asInt(0), cached(usage));
	}

	/** Server-sent chunks; usage arrives in the last one, under {@code usage} or {@code x_groq.usage}. */
	@Override
	public Completion stream(String systemPrompt, String userPrompt, int maxOutputTokens, Consumer<String> delta) {
		var body = request(systemPrompt, userPrompt, maxOutputTokens).put("stream", true);
		body.putObject("stream_options").put("include_usage", true);
		StringBuilder text = new StringBuilder();
		int[] tokens = new int[3];
		HttpJson.stream(mapper, url, "Authorization", "Bearer " + apiKey, body, chunk -> {
			String piece = chunk.path("choices").path(0).path("delta").path("content").asString("");
			if (!piece.isEmpty()) {
				text.append(piece);
				delta.accept(piece);
			}
			JsonNode usage = chunk.path("usage").isObject() ? chunk.path("usage") : chunk.path("x_groq").path("usage");
			if (usage.isObject()) {
				tokens[0] = usage.path("prompt_tokens").asInt(tokens[0]);
				tokens[1] = usage.path("completion_tokens").asInt(tokens[1]);
				tokens[2] = Math.max(tokens[2], cached(usage));
			}
		});
		return new Completion(text.toString(), tokens[0], tokens[1], tokens[2]);
	}

	private tools.jackson.databind.node.ObjectNode request(String systemPrompt, String userPrompt, int maxOutputTokens) {
		var body = mapper.createObjectNode().put("model", model).put("temperature", 0.2)
				.put("max_completion_tokens", maxOutputTokens);
		if (model.contains("gpt-oss")) body.put("reasoning_effort", "low");
		var messages = body.putArray("messages");
		messages.addObject().put("role", "system").put("content", systemPrompt);
		messages.addObject().put("role", "user").put("content", userPrompt);
		return body;
	}

	private static int cached(JsonNode usage) {
		return usage.path("prompt_tokens_details").path("cached_tokens").asInt(0);
	}
}
