package com.lumio.ai.infrastructure;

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
		var body = mapper.createObjectNode();
		body.putObject("systemInstruction").putArray("parts").addObject().put("text", systemPrompt);
		body.putArray("contents").addObject().put("role", "user").putArray("parts").addObject().put("text", userPrompt);
		body.putObject("generationConfig").put("temperature", 0.2).put("maxOutputTokens", maxOutputTokens)
				.put("responseMimeType", "application/json");
		JsonNode root = HttpJson.post(mapper, url + model + ":generateContent", "x-goog-api-key", apiKey, body);
		StringBuilder text = new StringBuilder();
		root.path("candidates").path(0).path("content").path("parts")
				.forEach(part -> text.append(part.path("text").asString("")));
		JsonNode usage = root.path("usageMetadata");
		return new Completion(text.toString(), usage.path("promptTokenCount").asInt(0),
				usage.path("candidatesTokenCount").asInt(0) + usage.path("thoughtsTokenCount").asInt(0));
	}
}
