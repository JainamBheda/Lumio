package com.lumio.contacts.domain;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What an address is, from the address alone: valid syntax, the kind of mailbox its local part names, and whether
 * its domain is a personal mail provider, a throwaway service or a placeholder.
 */
public final class EmailRules {

	/** An address in running text. File names such as logo@2x.png are rejected by {@link #valid}. */
	static final Pattern ADDRESS = Pattern.compile(
			"(?<![\\p{L}\\p{N}._%+'-])([a-z0-9](?:[a-z0-9._%+'-]{0,62}[a-z0-9])?)"
					+ "@((?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,24})(?![\\p{L}\\p{N}-])",
			Pattern.CASE_INSENSITIVE);

	/** The kind of mailbox a local part names. */
	public enum Mailbox {
		/** Not for job applications: no-reply, privacy, billing, press and the like. Never used. */
		EXCLUDED,
		/** careers@, jobs@, hr@, talent@ and similar. */
		HIRING,
		/** info@, contact@, hello@ and similar. */
		GENERAL,
		/** Anything else, usually a person. */
		PERSONAL
	}

	private static final Set<String> FILE_ENDINGS = Set.of("png", "jpg", "jpeg", "gif", "svg", "webp", "avif", "css",
			"js", "ico", "bmp", "tif", "tiff", "mp4", "webm", "woff", "woff2", "ttf", "pdf", "json", "xml");

	private static final Set<String> EXCLUDED = Set.of("noreply", "no-reply", "no_reply", "donotreply",
			"do-not-reply", "do_not_reply", "mailer-daemon", "postmaster", "webmaster", "hostmaster", "abuse",
			"privacy", "dpo", "gdpr", "dataprotection", "data-protection", "legal", "compliance", "grievance",
			"grievances", "security", "unsubscribe", "billing", "invoice", "invoices", "accounts", "accounting",
			"payments", "finance", "sales", "press", "media", "pr", "investor", "investors", "ir", "partners",
			"partner", "partnerships", "partnership", "marketing", "support", "help", "helpdesk", "customercare",
			"care", "customer", "customerservice", "service", "services", "feedback", "complaint", "complaints",
			"orders", "returns", "refunds", "newsletter", "news", "notifications", "alerts", "bounce", "bounces",
			"root", "devnull", "accommodations", "accessibility", "fraud", "eeo", "vendor", "vendors", "procurement");

	/** Purposes that rule a mailbox out wherever they appear in it. */
	private static final Pattern NOT_FOR_APPLICATIONS = Pattern.compile("accommodation|accessib|investorrelation|grievance|"
			+ "dataprotection|(customer|people|tech|product|user|it)support$|customer(service|care|success)");
	/** Words that name a purpose and are not parts of people's names. */
	private static final Set<String> PURPOSES = Set.of("services", "service", "support", "helpdesk", "billing", "sales",
			"marketing", "privacy", "legal", "press", "investors", "investor", "accounts", "partnerships", "vendor", "orders");
	private static final Pattern GENERAL_START = Pattern.compile("^(info|hello|contact|enquir|inquir|team(?=.{4}))");

	private static final Set<String> HIRING = Set.of("careers", "career", "jobs", "job", "hr", "hrd", "hiring", "hire",
			"recruit", "recruiting", "recruitment", "recruiter", "recruiters", "talent", "talentacquisition", "ta",
			"people", "peopleops", "joinus", "join", "workwithus", "apply", "applications", "application", "resume",
			"resumes", "cv", "cvs", "humanresources", "placement", "placements", "internship", "internships", "intern",
			"interns", "campus", "freshers", "opportunities", "openings", "vacancies", "staffing", "hrteam", "talentteam");

	private static final Set<String> GENERAL = Set.of("info", "contact", "contactus", "hello", "hi", "hey", "enquiry",
			"enquiries", "inquiry", "inquiries", "admin", "office", "mail", "team", "general", "connect", "reachus",
			"query", "queries", "ask", "write", "writetous");

	private static final Set<String> FREE_MAIL = Set.of("gmail.com", "googlemail.com", "yahoo.com", "yahoo.co.in",
			"yahoo.in", "ymail.com", "rediffmail.com", "outlook.com", "outlook.in", "hotmail.com", "live.com",
			"msn.com", "icloud.com", "me.com", "aol.com", "protonmail.com", "proton.me", "zoho.com", "zohomail.in",
			"gmx.com", "mail.com", "yandex.com");

	private static final Set<String> DISPOSABLE = Set.of("mailinator.com", "guerrillamail.com", "guerrillamail.info",
			"sharklasers.com", "10minutemail.com", "tempmail.com", "temp-mail.org", "yopmail.com", "trashmail.com",
			"getnada.com", "dispostable.com", "maildrop.cc", "throwawaymail.com", "fakeinbox.com", "mailnesia.com",
			"mintemail.com", "mohmal.com", "emailondeck.com", "tempail.com", "burnermail.io", "tempr.email");

	/** Addresses that are examples in a form or template, not anyone's mailbox. */
	private static final Set<String> PLACEHOLDER_LOCALS = Set.of("name", "yourname", "your.name", "firstname",
			"first.last", "firstname.lastname", "you", "your", "youremail", "your.email", "email", "user", "username",
			"someone", "john.doe", "jane.doe", "johndoe", "janedoe", "xyz", "abc", "test", "sample", "example");
	private static final Set<String> PLACEHOLDER_DOMAINS = Set.of("domain.com", "yourdomain.com", "yourcompany.com",
			"company.com", "email.com", "website.com", "mydomain.com", "sentry.io", "wixpress.com", "sentry-next.wixpress.com");

	private EmailRules() {
	}

	/** The trimmed, lower-cased address, or empty when it isn't a usable address. */
	public static Optional<String> normalize(String raw) {
		if (raw == null) return Optional.empty();
		String email = raw.strip().toLowerCase(Locale.ROOT);
		if (email.startsWith("mailto:")) email = email.substring(7);
		return valid(email) ? Optional.of(email) : Optional.empty();
	}

	public static boolean valid(String email) {
		if (email == null || email.length() > 254) return false;
		var matcher = ADDRESS.matcher(email);
		if (!matcher.matches()) return false;
		String local = matcher.group(1);
		String domain = matcher.group(2).toLowerCase(Locale.ROOT);
		String ending = domain.substring(domain.lastIndexOf('.') + 1);
		return local.length() <= 64 && !local.contains("..") && !FILE_ENDINGS.contains(ending)
				&& !placeholder(email);
	}

	public static String local(String email) {
		return email.substring(0, email.indexOf('@'));
	}

	public static String domain(String email) {
		return email.substring(email.indexOf('@') + 1);
	}

	public static boolean placeholder(String email) {
		String lower = email.toLowerCase(Locale.ROOT);
		String domain = domain(lower);
		return PLACEHOLDER_LOCALS.contains(local(lower)) || PLACEHOLDER_DOMAINS.contains(domain)
				|| PLACEHOLDER_DOMAINS.stream().anyMatch(d -> domain.endsWith("." + d));
	}

	public static boolean freeMail(String domain) {
		return FREE_MAIL.contains(domain.toLowerCase(Locale.ROOT));
	}

	public static boolean disposable(String domain) {
		String lower = domain.toLowerCase(Locale.ROOT);
		return DISPOSABLE.contains(lower) || DISPOSABLE.stream().anyMatch(d -> lower.endsWith("." + d));
	}

	/** The kind of mailbox, judged from the local part only. */
	public static Mailbox mailbox(String email) {
		String lower = email.toLowerCase(Locale.ROOT);
		Mailbox kind = localPart(local(lower));
		if (kind != Mailbox.PERSONAL) return kind;
		// "acmeir@acme.com" is Acme's investor inbox: the employer's own name in front says nothing.
		String company = domain(lower).split("[.]")[0].replace("-", "");
		String compact = local(lower).replaceAll("[._+-]", "");
		return company.length() >= 3 && compact.startsWith(company) && compact.length() > company.length()
				? localPart(compact.substring(company.length())) : kind;
	}

	private static Mailbox localPart(String local) {
		String compact = local.replaceAll("[._+-]", "");
		String base = local.split("[+]")[0];
		if (EXCLUDED.contains(base) || EXCLUDED.contains(compact) || compact.startsWith("noreply")
				|| compact.startsWith("donotreply") || compact.contains("unsubscribe") || compact.contains("bounce")
				|| NOT_FOR_APPLICATIONS.matcher(compact).find()) {
			return Mailbox.EXCLUDED;
		}
		if (HIRING.contains(base) || HIRING.contains(compact) || compact.contains("career") || compact.contains("recruit")
				|| compact.contains("talent") || compact.contains("hiring") || compact.contains("resume")
				|| compact.contains("placement") || base.matches("hr[._-].*|.*[._-]hr|jobs[._-].*|.*[._-]jobs")) {
			return Mailbox.HIRING;
		}
		// "guest.services" and "info.uk": a word of the mailbox names its purpose, not a person.
		List<String> words = List.of(local.split("[._+-]"));
		if (words.size() > 1 && words.stream().anyMatch(PURPOSES::contains)) return Mailbox.EXCLUDED;
		if (GENERAL.contains(base) || GENERAL.contains(compact) || words.size() > 1 && GENERAL.contains(words.get(0))
				|| GENERAL_START.matcher(compact).find()) {
			return Mailbox.GENERAL;
		}
		return Mailbox.PERSONAL;
	}
}
