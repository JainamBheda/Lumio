package com.lumio.profile.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A question from an application form. Two forms asking the same thing differ in case, punctuation and "required"
 * marks, so answers are looked up by {@link #key}. Questions about protected characteristics, health, identity
 * documents and consent are never saved: the candidate answers those on the form each time.
 */
public final class FormQuestion {

	public static final int MAX_LENGTH = 300;

	private static final Pattern MARKS = Pattern.compile("\\((?:required|optional)\\)", Pattern.CASE_INSENSITIVE);
	private static final Pattern NOT_WORDS = Pattern.compile("[^\\p{L}\\p{M}\\p{N}+#]+");

	/** The extension keeps the same list (extension/src/match.js), so it never offers to save these. */
	private static final Pattern PRIVATE = Pattern.compile("\\b(?:gender|sex|pronouns?|transgender|sexual|lgbtq?\\w*|race|racial|"
			+ "ethnic\\w*|hispanic|latin[aox]|caste|tribe|religio\\w*|faith|marital|married|pregnan\\w*|disabilit\\w*|disabled|"
			+ "veteran\\w*|military|date of birth|birth ?date|birthday|dob|age|medical|health condition\\w*|illness\\w*|criminal|"
			+ "convict\\w*|felony|aadhaa?r|pan (?:card|number|no)|passport|social security|ssn|national id\\w*|bank account|ifsc|"
			+ "password|passcode|otp|signature|consent|i agree|i accept|i certify|i acknowledge|i confirm|privacy (?:policy|notice)|"
			+ "terms (?:and conditions|of (?:service|use))|demographic\\w*|equal opportunity|eeoc?)\\b");

	private FormQuestion() {
	}

	/** The question in lower case with punctuation and "(required)" marks removed; empty when nothing is left. */
	public static String key(String question) {
		if (question == null) return "";
		String words = NOT_WORDS.matcher(MARKS.matcher(question).replaceAll(" ")).replaceAll(" ");
		return words.strip().toLowerCase(Locale.ROOT);
	}

	/** Whether the candidate should answer this on the form each time instead of saving it. */
	public static boolean isPrivate(String question) {
		return PRIVATE.matcher(key(question)).find();
	}
}
