package com.lumio.ai.api;

/** A model vendor that turns two prompts into JSON text. Business code depends only on this. */
public interface TextProvider {

	/** Configuration name, for example {@code groq}. */
	String id();

	/** Name shown to candidates when they are asked for consent. */
	String displayName();

	String model();

	/** A key is set and an operator has recorded both the data terms and privacy reviews. */
	boolean ready();

	Completion complete(String systemPrompt, String userPrompt, int maxOutputTokens);

	record Completion(String text, int inputTokens, int outputTokens) { }
}
