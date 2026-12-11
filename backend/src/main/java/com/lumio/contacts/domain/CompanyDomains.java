package com.lumio.contacts.domain;

import java.net.URI;
import java.text.Normalizer;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Works out an employer's own web domain from what is already known about it, without searching for it. In order:
 * an operator's choice, the website on its source record, its careers page source, the hosts of its apply links,
 * and the domains of addresses its public postings give. The last two count only when the domain carries the
 * employer's name, so a recruiting agency's or a job board's domain is never taken for the employer's.
 */
public final class CompanyDomains {

	/** Hosts of job boards, applicant tracking systems, link shorteners and form builders. */
	private static final Set<String> JOB_BOARDS = Set.of("greenhouse.io", "lever.co", "ashbyhq.com", "workable.com",
			"smartrecruiters.com", "myworkdayjobs.com", "workday.com", "recruitee.com", "personio.de", "personio.com",
			"bamboohr.com", "jobvite.com", "icims.com", "taleo.net", "successfactors.com", "successfactors.eu",
			"breezy.hr", "zohorecruit.com", "zohorecruit.in", "freshteam.com", "keka.com", "darwinbox.in",
			"darwinbox.com", "jobicy.com", "remoteok.com", "remoteok.io", "linkedin.com", "naukri.com", "indeed.com",
			"glassdoor.com", "glassdoor.co.in", "instahyre.com", "wellfound.com", "angel.co", "cutshort.io",
			"hirist.com", "hirist.tech", "iimjobs.com", "foundit.in", "monsterindia.com", "shine.com",
			"internshala.com", "unstop.com", "google.com", "forms.gle", "goo.gl", "bit.ly", "tinyurl.com",
			"typeform.com", "notion.site", "notion.so", "jotform.com", "hackerearth.com", "hackerrank.com",
			"apna.co", "workindia.in", "teamtailor.com", "rippling.com", "rippling-ats.com", "gem.com", "dover.com",
			"homerun.co", "trakstar.com", "applytojob.com", "jazzhr.com", "pinpointhq.com", "join.com", "lnkd.in");
	private static final Set<String> SECOND_LEVEL = Set.of("co", "com", "net", "org", "ac", "gov", "edu", "nic",
			"res", "gen", "firm", "ind", "ltd", "plc", "or", "ne", "go");
	private static final Set<String> NAME_NOISE = Set.of("pvt", "private", "ltd", "limited", "inc", "llc", "llp",
			"technologies", "technology", "tech", "solutions", "services", "software", "systems", "labs", "lab",
			"india", "global", "group", "the", "and", "company", "co", "corp", "corporation", "consulting", "digital");

	/** How the domain was learned; stored with it. */
	public enum Source {
		OPERATOR, WEBSITE, CAREERS_PAGE, APPLY_URL, POSTING_EMAIL
	}

	public record Inferred(String domain, Source source) { }

	private CompanyDomains() {
	}

	/** The lower-cased host of a URL, or null. */
	public static String host(String url) {
		if (url == null || url.isBlank()) return null;
		try {
			String host = URI.create(url.strip()).getHost();
			return host == null ? null : host.toLowerCase(Locale.ROOT).replaceAll("\\.$", "");
		}
		catch (IllegalArgumentException exception) {
			return null;
		}
	}

	/**
	 * The registrable part of a host: careers.acme.com is acme.com, jobs.acme.co.in is acme.co.in. Without a public
	 * suffix list this treats a two-letter country code under a common second level (co, com, org, ac...) as the
	 * suffix. Returns null for an address or a single label.
	 */
	public static String registrable(String host) {
		if (host == null) return null;
		String clean = host.toLowerCase(Locale.ROOT).replaceAll("\\.$", "");
		if (clean.matches("[0-9.]+") || clean.contains(":") || !clean.contains(".")) return null;
		String[] labels = clean.split("\\.");
		int keep = labels.length >= 3 && labels[labels.length - 1].length() == 2
				&& SECOND_LEVEL.contains(labels[labels.length - 2]) ? 3 : 2;
		if (labels.length < keep) return null;
		return String.join(".", List.of(labels).subList(labels.length - keep, labels.length));
	}

	public static boolean jobBoard(String host) {
		if (host == null) return false;
		String lower = host.toLowerCase(Locale.ROOT);
		return JOB_BOARDS.stream().anyMatch(board -> lower.equals(board) || lower.endsWith("." + board));
	}

	/** Whether a host belongs to the domain: the domain itself or one of its subdomains. */
	public static boolean sameSite(String host, String domain) {
		if (host == null || domain == null) return false;
		String lower = host.toLowerCase(Locale.ROOT);
		return lower.equals(domain) || lower.endsWith("." + domain);
	}

	/** Whether the first label of a domain carries a word of the employer's name. */
	public static boolean carriesName(String domain, String companyName) {
		if (domain == null || companyName == null) return false;
		String label = fold(domain.substring(0, domain.indexOf('.') < 0 ? domain.length() : domain.indexOf('.')))
				.replaceAll("[^a-z0-9]", "");
		String compact = fold(companyName).replaceAll("[^a-z0-9]", "");
		if (label.length() >= 4 && compact.startsWith(label)) return true;
		for (String word : fold(companyName).split("[^a-z0-9]+")) {
			if (word.length() >= 3 && !NAME_NOISE.contains(word) && label.contains(word)) return true;
		}
		return false;
	}

	/**
	 * The employer's domain from public facts, best evidence first. {@code links} are its apply and listing links;
	 * {@code postingEmails} the addresses its public postings give.
	 */
	public static Optional<Inferred> infer(String companyName, String website, Collection<String> careersPages,
			Collection<String> links, Collection<String> postingEmails) {
		String fromWebsite = usable(website);
		if (fromWebsite != null) return Optional.of(new Inferred(fromWebsite, Source.WEBSITE));
		for (String page : careersPages) {
			String domain = usable(page);
			if (domain != null) return Optional.of(new Inferred(domain, Source.CAREERS_PAGE));
		}
		String fromLinks = mostCommon(links.stream().map(CompanyDomains::usable).toList(), companyName);
		if (fromLinks != null) return Optional.of(new Inferred(fromLinks, Source.APPLY_URL));
		String fromEmails = mostCommon(postingEmails.stream()
				.map(EmailRules::domain)
				.filter(domain -> !EmailRules.freeMail(domain) && !EmailRules.disposable(domain))
				.map(CompanyDomains::registrable).toList(), companyName);
		return fromEmails == null ? Optional.empty() : Optional.of(new Inferred(fromEmails, Source.POSTING_EMAIL));
	}

	/** A domain an operator typed: a bare domain or a URL, reduced to its registrable part. */
	public static Optional<String> parse(String value) {
		if (value == null || value.isBlank() || value.length() > 253) return Optional.empty();
		String text = value.strip().toLowerCase(Locale.ROOT);
		String host = text.contains("://") ? host(text) : text.replaceAll("/.*$", "");
		if (host == null || !host.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+")) {
			return Optional.empty();
		}
		String domain = registrable(host);
		return domain == null || jobBoard(domain) || EmailRules.freeMail(domain) ? Optional.empty() : Optional.of(domain);
	}

	private static String usable(String url) {
		String host = host(url);
		if (host == null || jobBoard(host)) return null;
		String domain = registrable(host);
		return domain == null || EmailRules.freeMail(domain) ? null : domain;
	}

	private static String mostCommon(List<String> domains, String companyName) {
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (String domain : domains) {
			if (domain != null && !jobBoard(domain) && carriesName(domain, companyName)) counts.merge(domain, 1, Integer::sum);
		}
		return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
	}

	private static String fold(String value) {
		return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
	}
}
