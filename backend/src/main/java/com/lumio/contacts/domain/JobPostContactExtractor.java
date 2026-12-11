package com.lumio.contacts.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the addresses a job posting itself gives for applications. Addresses spelled out for people to read
 * ("careers [at] acme [dot] com") are read too, because the posting asks applicants to use them. Addresses for
 * other purposes (privacy, accommodations, fraud warnings, no-reply) are left out.
 */
public final class JobPostContactExtractor {

	private static final Pattern SPELLED_AT = Pattern.compile(
			"\\s*(?:(?i:\\[\\s*at\\s*\\]|\\(\\s*at\\s*\\)|\\{\\s*at\\s*\\}|<\\s*at\\s*>)|\\s+AT\\s+)\\s*");
	private static final Pattern SPELLED_DOT = Pattern.compile(
			"\\s*(?:(?i:\\[\\s*dot\\s*\\]|\\(\\s*dot\\s*\\)|\\{\\s*dot\\s*\\}|<\\s*dot\\s*>)|\\s+DOT\\s+)\\s*");

	private JobPostContactExtractor() {
	}

	/** Addresses in the posting text, one per address, the most specific reading kept. */
	public static List<FoundAddress> extract(String text, String sourceUrl) {
		Map<String, FoundAddress> found = new LinkedHashMap<>();
		if (text == null || text.isBlank()) return List.of();
		String previous = "";
		for (String line : text.split("\\R")) {
			if (line.isBlank()) continue;
			read(line, line, previous, sourceUrl, FoundAddress.How.TEXT, found);
			String spelled = SPELLED_DOT.matcher(SPELLED_AT.matcher(line).replaceAll("@")).replaceAll(".");
			if (!spelled.equals(line)) read(spelled, line, previous, sourceUrl, FoundAddress.How.SPELLED_OUT, found);
			previous = line;
		}
		return List.copyOf(found.values());
	}

	private static void read(String line, String original, String previous, String sourceUrl, FoundAddress.How how,
			Map<String, FoundAddress> found) {
		Matcher matcher = EmailRules.ADDRESS.matcher(line);
		while (matcher.find()) {
			var normalized = EmailRules.normalize(matcher.group());
			if (normalized.isEmpty()) continue;
			String email = normalized.get();
			if (how == FoundAddress.How.SPELLED_OUT && original.toLowerCase(java.util.Locale.ROOT).contains(email)) continue;
			EmailRules.Mailbox mailbox = EmailRules.mailbox(email);
			if (mailbox == EmailRules.Mailbox.EXCLUDED) continue;
			String sentence = AddressContext.sentence(line, matcher.start(), matcher.end());
			String context = previous + " " + sentence;
			if (mailbox != EmailRules.Mailbox.HIRING && AddressContext.notForApplications(sentence)) continue;
			String[] person = mailbox == EmailRules.Mailbox.PERSONAL
					? AddressContext.name(line, matcher.start(), matcher.end(), email) : new String[] {null, null};
			ContactType type = AddressContext.type(mailbox, context, person[1]);
			keepBest(found, new FoundAddress(email, person[0], person[1], type, sentence, sourceUrl, how));
		}
	}

	/** One reading per address: a named one beats an unnamed one, a hiring reading beats a general one. */
	static void keepBest(Map<String, FoundAddress> found, FoundAddress next) {
		FoundAddress current = found.get(next.email());
		if (current == null || rank(next) < rank(current)) found.put(next.email(), next);
	}

	private static int rank(FoundAddress address) {
		int type = switch (address.type()) {
			case RECRUITER -> 0;
			case HIRING_MANAGER -> 1;
			case GENERIC_INBOX -> 2;
			case EMPLOYEE -> 3;
			case GENERAL_INBOX -> 4;
		};
		return (address.named() ? 0 : 10) + type;
	}

	/** Every address in a text, for working out the employer's domain. */
	public static List<String> addresses(String text) {
		List<String> result = new ArrayList<>();
		if (text == null) return result;
		Matcher matcher = EmailRules.ADDRESS.matcher(text);
		while (matcher.find()) EmailRules.normalize(matcher.group()).ifPresent(result::add);
		return result;
	}
}
