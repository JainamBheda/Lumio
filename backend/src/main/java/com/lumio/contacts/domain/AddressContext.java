package com.lumio.contacts.domain;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the words around an address: the sentence it sits in, what it is for, and a name written next to it. */
final class AddressContext {

	/** Words around an address that say it isn't for job applications. */
	private static final Pattern NOT_FOR_APPLICATIONS = Pattern.compile("(?i)\\b(press|media enquir|investor|privacy|"
			+ "data protection|grievance|security|vulnerabilit|legal|billing|invoice|customer (?:support|service|care)|support team|"
			+ "sales|partnership|vendor|accommodation|disabilit|accessib|fraud|scam|phishing|eeo\\b|equal (employment )?"
			+ "opportunity|unsubscribe|reasonable adjustment)");
	private static final Pattern MANAGER = Pattern.compile("(?i)\\b(hiring manager|reporting to|reports to|"
			+ "engineering manager|team lead|head of|co-?founder|founder|\\bcto\\b|\\bceo\\b)");
	private static final Pattern RECRUITING = Pattern.compile("(?i)(recruit|talent|\\bhr\\b|human resources|"
			+ "people team|hiring team|\\bcv\\b|cvs\\b|resume|résumé|portfolio|\\bapply\\b|application|"
			+ "interested candidates|candidates can|send (?:us )?your|share your|reach out)");

	/** Two or three capitalised words, possibly followed by a role, right before the address. */
	private static final Pattern NAME_BEFORE = Pattern.compile("(\\p{Lu}\\p{Ll}+(?: \\p{Lu}\\p{Ll}+){1,3})"
			+ "(?:\\s*,\\s*(\\p{L}[\\p{L} &/-]{2,60}?))?(?:\\s*(?:[(<\\[:,\\u2013\\u2014-]|\\bat\\b|\\bon\\b|\\bvia\\b)){0,2}\\s*$");
	/** A name in brackets right after the address. */
	private static final Pattern NAME_AFTER = Pattern.compile("^\\s*[(<\\[]\\s*(\\p{Lu}\\p{Ll}+(?: \\p{Lu}\\p{Ll}+){1,2})"
			+ "\\s*[)>\\]]");
	/** Leading words that are not part of a name: "Contact Priya Raman" is Priya Raman. */
	private static final Set<String> NOT_NAMES = Set.of("contact", "email", "e-mail", "mail", "send", "write", "reach",
			"please", "ping", "message", "dear", "our", "your", "the", "recruiter", "recruiting", "talent", "partner",
			"acquisition", "hiring", "manager", "lead", "hr", "human", "resources", "people", "team", "careers", "apply",
			"applications", "resume", "note", "interested", "candidates", "questions", "queries", "to", "or", "and",
			"senior", "head", "director", "specialist", "associate", "executive", "coordinator", "india", "regards",
			"thanks", "thank", "you", "share", "with", "for", "at", "via", "on", "by", "from", "cc", "attn", "ms", "mr",
			"mrs", "dr", "linkedin", "github", "website", "office", "address", "phone", "mobile");
	private static final Pattern ROLE_WORDS = Pattern.compile("(?i)(recruit|talent|\\bhr\\b|human resources|people|"
			+ "hiring|manager|lead|head|director|partner|acquisition|founder|engineer|specialist|executive|coordinator)");

	private AddressContext() {
	}

	/** The sentence holding {@code start}..{@code end} in {@code line}, trimmed to 300 characters around it. */
	static String sentence(String line, int start, int end) {
		int from = 0;
		Matcher breaks = Pattern.compile("[.!?](?=\\s)").matcher(line);
		int to = line.length();
		while (breaks.find()) {
			if (breaks.end() <= start) from = breaks.end();
			else if (breaks.start() >= end) {
				to = breaks.end();
				break;
			}
		}
		String sentence = line.substring(from, to).strip();
		if (sentence.length() <= 300) return sentence;
		int offset = Math.max(0, start - from - 140);
		return sentence.substring(offset, Math.min(sentence.length(), offset + 297)).strip() + "...";
	}

	/** Whether the words around a personal or general address say it is for something other than applications. */
	static boolean notForApplications(String context) {
		return NOT_FOR_APPLICATIONS.matcher(context).find() && !RECRUITING.matcher(context).find();
	}

	/** The type of an address, from its mailbox kind and the words around it. */
	static ContactType type(EmailRules.Mailbox mailbox, String context, String role) {
		return switch (mailbox) {
			case HIRING -> ContactType.GENERIC_INBOX;
			case GENERAL -> ContactType.GENERAL_INBOX;
			default -> {
				String words = context + " " + (role == null ? "" : role);
				if (MANAGER.matcher(words).find() && !Pattern.compile("(?i)recruit|talent|\\bhr\\b").matcher(role == null ? "" : role).find()) {
					yield ContactType.HIRING_MANAGER;
				}
				yield RECRUITING.matcher(words).find() ? ContactType.RECRUITER : ContactType.EMPLOYEE;
			}
		};
	}

	/** A name and role written right next to the address, kept only when the address contains part of the name. */
	static String[] name(String line, int start, int end, String email) {
		String before = line.substring(Math.max(0, start - 120), start);
		Matcher matcher = NAME_BEFORE.matcher(before);
		if (matcher.find()) {
			String name = trimName(matcher.group(1));
			String role = matcher.group(2) == null ? null : matcher.group(2).strip();
			if (role != null && !ROLE_WORDS.matcher(role).find()) role = null;
			if (name != null && matchesAddress(name, email)) return new String[] {name, role};
		}
		Matcher after = NAME_AFTER.matcher(line.substring(end));
		if (after.find()) {
			String name = trimName(after.group(1));
			if (name != null && matchesAddress(name, email)) return new String[] {name, null};
		}
		return new String[] {null, null};
	}

	private static String trimName(String raw) {
		List<String> words = Arrays.asList(raw.strip().split(" "));
		int first = 0;
		while (first < words.size() && NOT_NAMES.contains(words.get(first).toLowerCase(Locale.ROOT))) first++;
		int last = words.size();
		while (last > first && NOT_NAMES.contains(words.get(last - 1).toLowerCase(Locale.ROOT))) last--;
		List<String> kept = words.subList(first, last);
		return kept.size() >= 2 && kept.size() <= 3 ? String.join(" ", kept) : null;
	}

	private static boolean matchesAddress(String name, String email) {
		String local = fold(EmailRules.local(email));
		for (String part : name.split(" ")) {
			String token = fold(part);
			if (token.length() >= 3 && local.contains(token)) return true;
		}
		return false;
	}

	private static String fold(String value) {
		return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
	}
}
