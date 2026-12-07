package com.lumio.contacts.domain;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the addresses an employer's own web page shows: mailto links, addresses in the visible text and contact
 * points in its structured data. Addresses the site hides from automated readers (Cloudflare email protection) are
 * counted and left alone. Spelled-out addresses are not read here: on a website they are a request not to be
 * collected.
 */
public final class SiteContactExtractor {

	private static final Pattern JSON_LD = Pattern.compile(
			"<script[^>]*type\\s*=\\s*[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
	private static final Pattern JSON_EMAIL = Pattern.compile("\"email\"\\s*:\\s*\"(?:mailto:)?([^\"]{3,254})\"",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern JSON_CONTACT_TYPE = Pattern.compile("\"contactType\"\\s*:\\s*\"([^\"]{1,80})\"",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern MAILTO = Pattern.compile("href\\s*=\\s*[\"']\\s*mailto:([^\"'?#]+)",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern HIDDEN_VALUE = Pattern.compile("data-cfemail\\s*=", Pattern.CASE_INSENSITIVE);
	private static final Pattern HIDDEN_LINK = Pattern.compile("/cdn-cgi/l/email-protection", Pattern.CASE_INSENSITIVE);
	private static final Pattern SCRIPT_STYLE = Pattern.compile(
			"<(script|style|noscript|template|svg)\\b[^>]*>.*?</\\1>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
	private static final Pattern BLOCK = Pattern.compile("(?i)</?(p|div|br|li|ul|ol|h[1-6]|tr|td|section|footer|header|"
			+ "article|address|dd|dt)\\b[^>]*>");
	private static final Pattern TAG = Pattern.compile("<[^>]+>");
	private static final Pattern ENTITY = Pattern.compile("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);");
	private static final Pattern LINK = Pattern.compile("<a\\b[^>]*\\bhref\\s*=\\s*[\"']([^\"'#]+)[\"'][^>]*>(.*?)</a>",
			Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

	/** Pages worth reading for contacts, best first. */
	private static final List<Pattern> PAGE_KINDS = List.of(
			Pattern.compile("(?i)contact|reach-us|get-in-touch"),
			Pattern.compile("(?i)career|jobs?\\b|join|hiring|work-with-us|openings|vacanc"),
			Pattern.compile("(?i)about|company"),
			Pattern.compile("(?i)team|people|leadership"));

	private SiteContactExtractor() {
	}

	/** Addresses on a page and how many it hides from automated readers. */
	public record PageContacts(List<FoundAddress> addresses, int hidden) { }

	public static PageContacts extract(String html, URI page) {
		if (html == null || html.isBlank()) return new PageContacts(List.of(), 0);
		Map<String, FoundAddress> found = new LinkedHashMap<>();
		String url = page.toString();
		boolean hiringPage = PAGE_KINDS.get(1).matcher(page.getPath() == null ? "" : page.getPath()).find();

		Matcher ld = JSON_LD.matcher(html);
		while (ld.find()) {
			String block = ld.group(1);
			Matcher type = JSON_CONTACT_TYPE.matcher(block);
			String contactType = type.find() ? type.group(1) : "";
			Matcher email = JSON_EMAIL.matcher(block);
			String evidence = contactType.isBlank() ? "Listed in the page's structured data"
					: "Contact point in the page's structured data: " + contactType;
			while (email.find()) {
				add(found, email.group(1), contactType + (hiringPage ? " careers" : ""), null, evidence, url,
						FoundAddress.How.STRUCTURED_DATA);
			}
		}

		String text = visibleText(html);
		Matcher mailto = MAILTO.matcher(html);
		while (mailto.find()) {
			for (String raw : URLDecoder.decode(mailto.group(1).replace("+", "%2B"), StandardCharsets.UTF_8).split("[,;]")) {
				var email = EmailRules.normalize(raw);
				if (email.isEmpty()) continue;
				int at = text.toLowerCase(Locale.ROOT).indexOf(email.get());
				String sentence = at < 0 ? null : AddressContext.sentence(lineAt(text, at), offsetInLine(text, at),
						offsetInLine(text, at) + email.get().length());
				String[] person = at < 0 ? new String[] {null, null}
						: AddressContext.name(lineAt(text, at), offsetInLine(text, at),
								offsetInLine(text, at) + email.get().length(), email.get());
				add(found, email.get(), (sentence == null ? "" : sentence) + (hiringPage ? " careers" : ""), person,
						sentence, url, FoundAddress.How.MAILTO);
			}
		}

		for (String line : text.split("\n")) {
			Matcher matcher = EmailRules.ADDRESS.matcher(line);
			while (matcher.find()) {
				var email = EmailRules.normalize(matcher.group());
				if (email.isEmpty()) continue;
				String sentence = AddressContext.sentence(line, matcher.start(), matcher.end());
				String[] person = AddressContext.name(line, matcher.start(), matcher.end(), email.get());
				add(found, email.get(), sentence + (hiringPage ? " careers" : ""), person, sentence, url,
						FoundAddress.How.TEXT);
			}
		}
		return new PageContacts(List.copyOf(found.values()), hidden(html));
	}

	/**
	 * Links on the same site worth reading for contacts, best first: contact pages, then careers, about and team
	 * pages. Links to job boards are skipped; their addresses belong to the board, not the employer.
	 */
	public static List<URI> contactPages(String html, URI page, String domain) {
		Map<URI, Integer> ranked = new LinkedHashMap<>();
		Matcher matcher = LINK.matcher(html == null ? "" : html);
		while (matcher.find()) {
			URI link;
			try {
				link = page.resolve(matcher.group(1).strip().replace(" ", "%20")).normalize();
			}
			catch (IllegalArgumentException exception) {
				continue;
			}
			String host = link.getHost() == null ? "" : link.getHost().toLowerCase(Locale.ROOT);
			if (!List.of("http", "https").contains(String.valueOf(link.getScheme()).toLowerCase(Locale.ROOT))
					|| !CompanyDomains.sameSite(host, domain) || CompanyDomains.jobBoard(host)) continue;
			URI clean = stripQuery(link);
			if (clean.getPath() == null || clean.getPath().length() <= 1 || clean.equals(stripQuery(page))) continue;
			String label = clean.getPath() + " " + TAG.matcher(matcher.group(2)).replaceAll(" ");
			for (int kind = 0; kind < PAGE_KINDS.size(); kind++) {
				if (PAGE_KINDS.get(kind).matcher(label).find()) {
					ranked.merge(clean, kind, Math::min);
					break;
				}
			}
		}
		List<Map.Entry<URI, Integer>> entries = new ArrayList<>(ranked.entrySet());
		entries.sort(Map.Entry.comparingByValue(Comparator.naturalOrder()));
		Set<URI> result = new LinkedHashSet<>();
		entries.forEach(entry -> result.add(entry.getKey()));
		return List.copyOf(result);
	}

	private static void add(Map<String, FoundAddress> found, String raw, String context, String[] person,
			String evidence, String url, FoundAddress.How how) {
		var normalized = EmailRules.normalize(raw);
		if (normalized.isEmpty()) return;
		String email = normalized.get();
		EmailRules.Mailbox mailbox = EmailRules.mailbox(email);
		if (mailbox == EmailRules.Mailbox.EXCLUDED) return;
		if (mailbox != EmailRules.Mailbox.HIRING && evidence != null && AddressContext.notForApplications(evidence)) return;
		String name = person == null || mailbox != EmailRules.Mailbox.PERSONAL ? null : person[0];
		String role = person == null || mailbox != EmailRules.Mailbox.PERSONAL ? null : person[1];
		ContactType type = AddressContext.type(mailbox, context, role);
		JobPostContactExtractor.keepBest(found, new FoundAddress(email, name, role, type, evidence, url, how));
	}

	/** Addresses a page protects from automated readers. Each usually appears once as a value, else as a link. */
	private static int hidden(String html) {
		int values = count(HIDDEN_VALUE.matcher(html));
		return values > 0 ? values : count(HIDDEN_LINK.matcher(html));
	}

	private static int count(Matcher matcher) {
		int count = 0;
		while (matcher.find()) count++;
		return count;
	}

	/** The page's readable text, one block per line, with scripts, styles and markup removed. */
	static String visibleText(String html) {
		String text = SCRIPT_STYLE.matcher(html).replaceAll(" ");
		text = BLOCK.matcher(text).replaceAll("\n");
		text = TAG.matcher(text).replaceAll(" ");
		text = unescape(text);
		StringBuilder result = new StringBuilder();
		for (String line : text.split("\n")) {
			String clean = line.replaceAll("[\\p{Z}\\t\\r]+", " ").strip();
			if (!clean.isEmpty()) result.append(clean).append('\n');
		}
		return result.toString();
	}

	private static String unescape(String text) {
		Matcher matcher = ENTITY.matcher(text);
		StringBuilder result = new StringBuilder();
		while (matcher.find()) {
			String entity = matcher.group(1);
			String replacement;
			if (entity.startsWith("#x") || entity.startsWith("#X")) replacement = codePoint(entity.substring(2), 16);
			else if (entity.startsWith("#")) replacement = codePoint(entity.substring(1), 10);
			else replacement = switch (entity.toLowerCase(Locale.ROOT)) {
				case "amp" -> "&";
				case "lt" -> "<";
				case "gt" -> ">";
				case "quot" -> "\"";
				case "apos" -> "'";
				case "nbsp" -> " ";
				case "commat" -> "@";
				case "period" -> ".";
				default -> matcher.group();
			};
			matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
		}
		matcher.appendTail(result);
		return result.toString();
	}

	private static String codePoint(String digits, int radix) {
		try {
			int value = Integer.parseInt(digits, radix);
			return Character.isValidCodePoint(value) ? new String(Character.toChars(value)) : " ";
		}
		catch (NumberFormatException exception) {
			return " ";
		}
	}

	private static String lineAt(String text, int index) {
		int start = text.lastIndexOf('\n', index - 1) + 1;
		int end = text.indexOf('\n', index);
		return text.substring(start, end < 0 ? text.length() : end);
	}

	private static int offsetInLine(String text, int index) {
		return index - (text.lastIndexOf('\n', index - 1) + 1);
	}

	private static URI stripQuery(URI uri) {
		try {
			return new URI(uri.getScheme(), uri.getAuthority(), uri.getPath(), null, null);
		}
		catch (java.net.URISyntaxException exception) {
			return uri;
		}
	}
}
