package com.lumio.common.logging;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Best-effort redaction of secrets and personal data in log values.
 *
 * <p>This is a safety net, not permission to log private data. Never log raw resume
 * text, credentials, tokens, or full request bodies. The patterns below cover the
 * common accidental leaks; new data classes need new explicit rules here.
 */
public final class PiiRedactor {

	private static final String REDACTED = "[REDACTED]";

	private static final Pattern SECRET_ASSIGNMENT = Pattern.compile(
			"(?i)\\b(password|passwd|secret|token|api[_-]?key|access[_-]?key|authorization|bearer)"
					+ "\\b(\\s*[=:]\\s*|\\s+)(.*)", Pattern.DOTALL);

	private static final Pattern RESUME_ASSIGNMENT = Pattern.compile(
			"(?i)\\b(resume|resumeText|resume_text|cv|cover_letter|coverLetter)"
					+ "\\b(\\s*[=:]\\s*)(.*)", Pattern.DOTALL);

	private static final Pattern JWT = Pattern.compile(
			"\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");

	private static final Pattern EMAIL = Pattern.compile(
			"(?i)\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b");

	private static final Pattern INDIAN_MOBILE = Pattern.compile(
			"(?<![A-Za-z0-9-])(?:\\+?91[-\\s]?)?[6-9]\\d{4}[-\\s]?\\d{5}(?![A-Za-z0-9-])");

	private static final Pattern CONTROL_CHARACTERS = Pattern.compile("[\\p{Cntrl}]+");

	private PiiRedactor() {
	}

	/**
	 * Redacts known secret and PII patterns from a single string.
	 *
	 * @param value raw value, may be {@code null}
	 * @return redacted value, or the original {@code null}
	 */
	public static String redact(String value) {
		if (value == null || value.isEmpty()) {
			return value;
		}

		String result = value;
		result = SECRET_ASSIGNMENT.matcher(result).replaceAll("$1$2" + REDACTED);
		result = RESUME_ASSIGNMENT.matcher(result).replaceAll("$1$2" + REDACTED);
		result = JWT.matcher(result).replaceAll(REDACTED);
		result = EMAIL.matcher(result).replaceAll(REDACTED);
		result = INDIAN_MOBILE.matcher(result).replaceAll(REDACTED);
		return CONTROL_CHARACTERS.matcher(result).replaceAll(" ");
	}

	/**
	 * Redacts every key and value in a map without mutating the source.
	 *
	 * @param values raw map, may be {@code null}
	 * @return a new map containing redacted values
	 */
	public static Map<String, String> redact(Map<String, String> values) {
		if (values == null || values.isEmpty()) {
			return new LinkedHashMap<>();
		}

		Map<String, String> result = new LinkedHashMap<>();
		values.forEach((key, value) -> result.put(redact(key), redact(value)));
		return result;
	}

}
