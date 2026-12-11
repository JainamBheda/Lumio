package com.lumio.ai.api;

import java.util.function.Consumer;

/** A model vendor that turns two prompts into text. Business code depends only on this. */
public interface TextProvider {

	/** Configuration name, for example {@code groq}. */
	String id();

	/** Name shown to candidates when they are asked for consent. */
	String displayName();

	String model();

	/** A key is set and an operator has recorded both the data terms and privacy reviews. */
	boolean ready();

	/** Asks for a JSON reply. */
	Completion complete(String systemPrompt, String userPrompt, int maxOutputTokens);

	/**
	 * Asks for a plain-text reply and hands each piece to {@code delta} as it arrives. Providers that can't stream
	 * hand over the whole reply once.
	 */
	default Completion stream(String systemPrompt, String userPrompt, int maxOutputTokens, Consumer<String> delta) {
		Completion completion = complete(systemPrompt, userPrompt, maxOutputTokens);
		delta.accept(completion.text());
		return completion;
	}

	/** {@code cachedInputTokens} are prompt tokens the provider served from its cache, when it says so. */
	record Completion(String text, int inputTokens, int outputTokens, int cachedInputTokens) {

		public Completion(String text, int inputTokens, int outputTokens) {
			this(text, inputTokens, outputTokens, 0);
		}
	}
}
