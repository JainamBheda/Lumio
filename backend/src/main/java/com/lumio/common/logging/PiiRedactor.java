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

	/** Addresses written to dodge scrapers, as job posts do: "jo [at] acme [dot] com", "jo (at) acme.com". */
	private static final Pattern SPELLED_EMAIL = Pattern.compile(
			"(?i)[A-Za-z0-9._%+-]+\\s*[\\[({<]\\s*at\\s*[\\])}>]\\s*[A-Za-z0-9-]+"
					+ "(?:\\s*(?:[\\[({<]\\s*dot\\s*[\\])}>]|\\.)\\s*[A-Za-z0-9-]+)+");

	/** The same in capitals without brackets: "jo AT acme DOT com". */
	private static final Pattern SPELLED_EMAIL_CAPS = Pattern.compile(
			"[A-Za-z0-9._%+-]+\\s+AT\\s+[A-Za-z0-9-]+(?:\\s+DOT\\s+[A-Za-z0-9-]+)+");

	/** Signed opt-out links ({@code o1.<address hash>.<signature>}): anyone holding one can opt that address out. */
	private static final Pattern OPT_OUT_TOKEN = Pattern.compile(
			"(?<![A-Za-z0-9_-])o1\\.[A-Za-z0-9_-]{43}\\.[A-Za-z0-9_-]{43}(?![A-Za-z0-9_-])");

	/** Links that stop a candidate's job alerts ({@code ja1.<random>}): anyone holding one can turn the alerts off. */
	private static final Pattern STOP_ALERTS_TOKEN = Pattern.compile(
			"(?<![A-Za-z0-9_-])ja1\\.[A-Za-z0-9_-]{43}(?![A-Za-z0-9_-])");

	/**
	 * Google OAuth credentials for the Gmail connection: access tokens ({@code ya29.}), refresh tokens ({@code 1//}) and
	 * authorization codes ({@code 4/}), and Lumio's sealed copies of them ({@code gt1.<key id>.<sealed>}).
	 */
	private static final Pattern GOOGLE_OAUTH = Pattern.compile(
			"(?<![A-Za-z0-9_/-])(?:ya29\\.[A-Za-z0-9_.-]{10,}|1//[A-Za-z0-9_-]{20,}|4/[A-Za-z0-9_-]{20,}"
					+ "|gt1\\.[0-9a-f]{12}\\.[A-Za-z0-9_-]{16,})");

	/** Browser extension keys ({@code plx_...}): anyone holding one can read the candidate's form answers and CV. */
	private static final Pattern EXTENSION_KEY = Pattern.compile("(?<![A-Za-z0-9_-])plx_[A-Za-z0-9_-]{20,}");

	/** LinkedIn sign-in credentials: the client secret ({@code WPL_AP1.}) and its long {@code AQ} codes and tokens. */
	private static final Pattern LINKEDIN_OAUTH = Pattern.compile(
			"(?<![A-Za-z0-9_-])(?:WPL_AP\\d+\\.[A-Za-z0-9._=+/-]{8,}|AQ[A-Za-z0-9_-]{60,})");

	/**
	 * Job feed keys that travel in request addresses: Adzuna's {@code app_id}/{@code app_key} query parameters and
	 * Jooble's key path ({@code /api/<key>}).
	 */
	private static final Pattern FEED_QUERY_KEY = Pattern.compile("(?i)\\b(app_key|app_id)=[^&\\s\"'<>]+");
	private static final Pattern JOOBLE_KEY = Pattern.compile("(?i)(jooble\\.[a-z.]+(?::\\d+)?/api/)[A-Za-z0-9-]{8,80}");

	private static final Pattern INDIAN_MOBILE = Pattern.compile(
			"(?<![A-Za-z0-9-])(?:\\+?91[-\\s]?)?[6-9]\\d{4}[-\\s]?\\d{5}(?![A-Za-z0-9-])");

	/** Phone numbers written with a country code, as in saved application answers: "+1 415-555-0100". */
	private static final Pattern INTERNATIONAL_PHONE = Pattern.compile(
			"(?<![A-Za-z0-9+])\\+\\d{1,3}[-\\s]?(?:\\(\\d{1,4}\\)[-\\s]?)?\\d(?:[-\\s]?\\d){5,12}(?![A-Za-z0-9])");

	/** Saved application answers named in a log line: pay, notice period and where the candidate may work. */
	private static final Pattern ANSWER_ASSIGNMENT = Pattern.compile(
			"(?i)\\b(expected_?pay|current_?pay|notice_?period|work_?countries)(\\s*[=:]\\s*)[^,;\\n]+");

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
		result = OPT_OUT_TOKEN.matcher(result).replaceAll(REDACTED);
		result = STOP_ALERTS_TOKEN.matcher(result).replaceAll(REDACTED);
		result = GOOGLE_OAUTH.matcher(result).replaceAll(REDACTED);
		result = EXTENSION_KEY.matcher(result).replaceAll(REDACTED);
		result = LINKEDIN_OAUTH.matcher(result).replaceAll(REDACTED);
		result = FEED_QUERY_KEY.matcher(result).replaceAll("$1=" + REDACTED);
		result = JOOBLE_KEY.matcher(result).replaceAll("$1" + REDACTED);
		result = EMAIL.matcher(result).replaceAll(REDACTED);
		result = SPELLED_EMAIL.matcher(result).replaceAll(REDACTED);
		result = SPELLED_EMAIL_CAPS.matcher(result).replaceAll(REDACTED);
		result = INDIAN_MOBILE.matcher(result).replaceAll(REDACTED);
		result = INTERNATIONAL_PHONE.matcher(result).replaceAll(REDACTED);
		result = ANSWER_ASSIGNMENT.matcher(result).replaceAll("$1$2" + REDACTED);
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
