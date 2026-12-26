package com.lumio.common.matching;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Job titles written different ways for the same work: "SDE-2", "Software Developer II" and "SWE" are one
 * role; "Backend Developer" and "Java Engineer" share a family. Rules only, so every result can be explained.
 *
 * <p>Listings store their family when analysed. After changing the rules here, bump
 * {@code JobDescriptionAnalysisService.VERSION} so stored families are recomputed.
 */
public final class TitleAliases {

	public enum Family {
		SOFTWARE, BACKEND, FRONTEND, FULL_STACK, MOBILE, DATA_ANALYST, DATA_SCIENCE, DATA_ENGINEERING, QA, DEVOPS,
		SECURITY, EMBEDDED, DESIGN, PRODUCT, MARKETING, SALES, HR, FINANCE, OPERATIONS, SUPPORT
	}

	/** {@code level} is STRONG, PARTIAL, WEAK or OFF_TARGET; {@code target} is the closest of the candidate's titles. */
	public record Fit(double value, String level, String target) { }

	private TitleAliases() { }

	/** Phrases rewritten to one spelling before comparing, in order. */
	private static final List<Map.Entry<Pattern, String>> PHRASES = List.of(
			// Titles typed as one word: "SoftwareEngineer", "datascientist".
			rule("\\bsoftware(?=(?:engineer|develop|dev\\b|test))", "software "),
			rule("\\b(\\p{L}{2,}?)(engineer|developer|programmer|analyst|designer|scientist|tester)(s?)\\b", "$1 $2$3"),
			rule("\\bs/w\\b|\\bsf?w\\b", " software "),
			rule("\\bfull[\\s-]*stack\\b", " fullstack "),
			rule("\\bfront[\\s-]*end\\b", " frontend "),
			rule("\\bback[\\s-]*end\\b", " backend "),
			rule("\\breact[\\s-]*native\\b", " reactnative "),
			rule("\\bui\\s*/\\s*ux\\b|\\bux\\s*/\\s*ui\\b", " design "),
			rule("\\bui\\s+(developer|engineer|dev)\\b", " frontend engineer "),
			rule("\\bsdet\\b", " qa engineer "),
			rule("\\bprogrammer analyst\\b", " software engineer "),
			rule("\\bpre[\\s-]*sales\\b", " presales "),
			rule("\\b(sde|swe)\\s*[-–]?\\s*(i{1,3}|iv|[1-4])?\\b", " software engineer "),
			rule("\\bmember of technical staff\\b|\\bmts\\b", " software engineer "),
			rule("\\bsite reliability\\b|\\bsre\\b", " devops "),
			rule("\\bquality (assurance|analyst|engineer)\\b|\\btest(ing)? (engineer|analyst)\\b|\\btester\\b", " qa "),
			rule("\\bmachine learning\\b|\\bml\\b|\\bartificial intelligence\\b|\\bai\\b", " ml "),
			rule("\\bdata scien(ce|tist)s?\\b", " ml scientist "),
			rule("\\bbig data\\b", " dataengineering "),
			rule("\\bdata engineer(ing)?\\b", " dataengineering engineer "),
			rule("\\b(associate )?product manager\\b|\\bapm\\b", " product manager "),
			rule("\\bcyber[\\s-]*security\\b|\\binfosec\\b", " security "),
			rule("\\.net\\b", " dotnet "),
			rule("\\bnode(\\.js|js)?\\b", " node "));

	/** Words that say nothing about the kind of work: levels, places, contract terms. */
	private static final Set<String> NOISE = Set.of("junior", "jr", "senior", "sr", "lead", "principal", "staff",
			"intern", "internship", "trainee", "associate", "fresher", "freshers", "graduate", "grad", "entry", "level",
			"mid", "i", "ii", "iii", "iv", "1", "2", "3", "4", "and", "of", "the", "for", "in", "at", "with", "a", "an",
			"to", "remote", "hybrid", "onsite", "india", "contract", "full", "time", "part", "role", "position",
			"opening", "urgent", "hiring", "immediate", "joiner", "joiners", "new", "team", "w", "m", "f", "x");

	/** Role words a candidate's own title is corrected to when it is one slip away, such as "enginer". */
	private static final List<String> SPELLINGS = List.of("software", "engineer", "developer", "programmer", "analyst",
			"scientist", "designer", "backend", "frontend", "fullstack", "android", "marketing", "accountant", "recruiter");

	/** Words almost every title has; they count only when a target has nothing more specific. */
	private static final Set<String> GENERIC = Set.of("engineer", "specialist", "consultant", "executive",
			"professional", "expert", "officer");

	private static final Map<String, String> STEMS = Map.ofEntries(Map.entry("developer", "engineer"),
			Map.entry("developers", "engineer"), Map.entry("dev", "engineer"), Map.entry("programmer", "engineer"),
			Map.entry("engineering", "engineer"), Map.entry("engineers", "engineer"), Map.entry("analysts", "analyst"),
			Map.entry("designers", "designer"), Map.entry("scientists", "scientist"), Map.entry("apps", "app"),
			Map.entry("applications", "application"));

	private static final Map<Family, Set<Family>> RELATED = Map.of(
			Family.SOFTWARE, EnumSet.of(Family.BACKEND, Family.FRONTEND, Family.FULL_STACK, Family.MOBILE,
					Family.DATA_ENGINEERING, Family.DEVOPS, Family.QA, Family.EMBEDDED),
			Family.FULL_STACK, EnumSet.of(Family.BACKEND, Family.FRONTEND),
			Family.DATA_SCIENCE, EnumSet.of(Family.DATA_ANALYST, Family.DATA_ENGINEERING),
			Family.DATA_ENGINEERING, EnumSet.of(Family.BACKEND, Family.DATA_ANALYST),
			Family.DEVOPS, EnumSet.of(Family.BACKEND, Family.SECURITY),
			Family.DESIGN, EnumSet.of(Family.FRONTEND, Family.PRODUCT),
			Family.MARKETING, EnumSet.of(Family.SALES),
			Family.OPERATIONS, EnumSet.of(Family.SUPPORT));

	/** The words of a title after aliases are applied and level words removed. */
	public static Set<String> words(String title) {
		if (title == null) return Set.of();
		String text = " " + title.toLowerCase(Locale.ROOT).replace('&', ' ') + " ";
		for (var phrase : PHRASES) text = phrase.getKey().matcher(text).replaceAll(phrase.getValue());
		Set<String> words = new LinkedHashSet<>();
		for (String word : text.split("[^\\p{L}\\p{N}+#]+")) {
			if (word.isBlank()) continue;
			String stem = STEMS.getOrDefault(word, word);
			if (!NOISE.contains(stem)) words.add(stem);
		}
		return words;
	}

	/**
	 * A title as the candidate typed it, with slips in common role words corrected. Only for candidates' titles:
	 * a listing is compared exactly as the employer wrote it.
	 */
	static String corrected(String target) {
		StringBuilder text = new StringBuilder();
		for (String word : target.strip().split("\\s+")) {
			String lower = word.toLowerCase(Locale.ROOT);
			String fixed = lower.length() < 6 || STEMS.containsKey(lower) || SPELLINGS.contains(lower) ? word
					: SPELLINGS.stream().filter(known -> oneSlip(lower, known)).findFirst().orElse(word);
			text.append(text.isEmpty() ? "" : " ").append(fixed);
		}
		return text.toString();
	}

	/** Whether two different words are one added, missing, wrong or swapped letter apart. */
	private static boolean oneSlip(String a, String b) {
		int start = 0;
		int shorter = Math.min(a.length(), b.length());
		while (start < shorter && a.charAt(start) == b.charAt(start)) start++;
		int end = 0;
		while (end < shorter - start && a.charAt(a.length() - 1 - end) == b.charAt(b.length() - 1 - end)) end++;
		String left = a.substring(start, a.length() - end);
		String right = b.substring(start, b.length() - end);
		return Math.max(left.length(), right.length()) == 1
				|| left.length() == 2 && right.length() == 2 && left.charAt(0) == right.charAt(1) && left.charAt(1) == right.charAt(0);
	}

	/** Whether a title a candidate typed names a kind of work Lumio can look for. */
	public static boolean recognised(String target) {
		return target != null && family(corrected(target)) != null;
	}

	/** The kind of work a title describes, or null when the title doesn't say. */
	public static Family family(String title) {
		return family(words(title));
	}

	private static Family family(Set<String> w) {
		if (w.isEmpty()) return null;
		// Words that name the role outrank the technologies a title happens to list.
		if (any(w, "fullstack", "mern", "mean")) return Family.FULL_STACK;
		if (any(w, "android", "ios", "mobile", "flutter", "reactnative")) return Family.MOBILE;
		// Loan collection teams call their early and late stages "frontend" and "backend".
		boolean collections = any(w, "collection", "collections");
		if (w.contains("frontend") && !collections) return Family.FRONTEND;
		if (w.contains("backend") && !collections) return Family.BACKEND;
		if (w.contains("qa") || w.contains("automation") && w.contains("test")) return Family.QA;
		// An analyst or manager of a platform does not run it.
		if (w.contains("devops") || any(w, "cloud", "infrastructure", "platform")
				&& !any(w, "data", "analyst", "manager", "director")) {
			return Family.DEVOPS;
		}
		if (any(w, "security", "penetration", "soc")) return Family.SECURITY;
		if (any(w, "embedded", "firmware", "vlsi", "fpga")) return Family.EMBEDDED;
		if (any(w, "ml", "scientist", "nlp", "vision", "deep")) return Family.DATA_SCIENCE;
		if (w.contains("dataengineering") || w.contains("etl")) return Family.DATA_ENGINEERING;
		// "Systems Engineer" is the usual graduate software title at Indian IT services firms.
		if (w.contains("engineer") && any(w, "system", "systems")) return Family.SOFTWARE;
		if (!w.contains("engineer")) {
			// Business roles; a title naming an engineer is technical whatever else it says.
			if (any(w, "finance", "financial", "accountant", "accounting", "audit", "auditor", "tax")) return Family.FINANCE;
			if (any(w, "hr", "recruiter", "recruiting", "recruitment", "talent", "human")) return Family.HR;
			if (any(w, "sales", "presales", "telesales", "telecaller", "bd", "bde", "bda", "bdm", "bdr", "sdr",
					"partnerships", "partnership", "counsellor", "counselor")
					|| w.contains("business") && w.contains("development")
					|| any(w, "account", "relationship") && any(w, "executive", "manager")) {
				return Family.SALES;
			}
			if (any(w, "marketing", "seo", "sem", "content", "growth", "brand", "social")) return Family.MARKETING;
			if (any(w, "operations", "logistics", "supply")) return Family.OPERATIONS;
			if (w.contains("support") || w.contains("customer") && !w.contains("analyst")) return Family.SUPPORT;
		}
		if (any(w, "analyst", "analytics", "bi", "mis")) return Family.DATA_ANALYST;
		if (any(w, "design", "designer")) return Family.DESIGN;
		if (w.contains("product") && any(w, "manager", "owner")) return Family.PRODUCT;
		if (any(w, "react", "angular", "vue", "javascript", "typescript", "web3")) return Family.FRONTEND;
		if (any(w, "java", "python", "node", "golang", "django", "spring", "php", "ruby", "dotnet", "c#", "rails")) {
			return Family.BACKEND;
		}
		if (any(w, "software", "web", "application", "app")) return Family.SOFTWARE;
		return null;
	}

	/** A candidate's target title, read once: the words that count, its role word and its family. */
	private record Target(Set<String> words, String role, Family family) { }

	private static final int TARGETS_REMEMBERED = 1_024;
	/** Every listing is compared with the same few target titles, so what was read of them is kept while in use. */
	private static final Map<String, Target> TARGETS = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Target> eldest) {
			return size() > TARGETS_REMEMBERED;
		}
	});

	private static Target target(String title) {
		Target known = TARGETS.get(title);
		if (known != null) return known;
		Set<String> all = words(corrected(title));
		Set<String> wanted = new LinkedHashSet<>(all);
		if (!GENERIC.containsAll(wanted)) wanted.removeAll(GENERIC);
		Target read = new Target(Collections.unmodifiableSet(wanted), role(all), family(all));
		TARGETS.put(title, read);
		return read;
	}

	/**
	 * How well a listing's title fits the titles a candidate is targeting: the share of the target's words the
	 * title contains, raised when both name the same or a related family. Null when there are no targets.
	 *
	 * <p>When both titles name unrelated families, the listing stays in range only if it also names the target's
	 * role (its last word, such as "engineer" or "analyst"): "Software Sales Executive" shares "software" with
	 * "Software Engineer" but is a sales role, while "Marketing Analyst" is still an analyst role.
	 */
	public static Fit fit(String jobTitle, List<String> targets) {
		if (targets == null || targets.isEmpty()) return null;
		Set<String> titleWords = words(jobTitle);
		Family titleFamily = family(titleWords);
		Fit best = null;
		boolean anyComparable = false;
		boolean allUnrelated = true;
		for (String target : targets) {
			Target wish = target(target);
			Set<String> wanted = wish.words();
			if (wanted.isEmpty()) continue;
			String role = wish.role();
			anyComparable = true;
			double coverage = (double) wanted.stream().filter(titleWords::contains).count() / wanted.size();
			Family targetFamily = wish.family();
			double familyScore = 0;
			if (titleFamily != null && targetFamily != null) {
				if (titleFamily == targetFamily) familyScore = 0.8;
				else if (related(titleFamily, targetFamily)) familyScore = 0.6;
			}
			boolean unrelated = titleFamily != null && targetFamily != null && familyScore == 0
					&& (coverage < 0.5 || !titleWords.contains(role));
			if (!unrelated) allUnrelated = false;
			// An unrelated role earns nothing for the words it happens to share.
			double value = unrelated ? 0 : Math.max(coverage, familyScore);
			if (best == null || value > best.value()) best = new Fit(value, null, target.strip());
		}
		if (!anyComparable) return null;
		String level = allUnrelated ? "OFF_TARGET" : best.value() >= 0.8 ? "STRONG" : best.value() >= 0.5 ? "PARTIAL" : "WEAK";
		return new Fit(best.value(), level, best.target());
	}

	/**
	 * At least PARTIAL: the same role, a related family or most of the target's words. Matches keeps only these;
	 * a WEAK title shares too little with every target to say it is the kind of work wanted.
	 */
	public static boolean inRange(Fit fit) {
		return fit != null && (fit.level().equals("STRONG") || fit.level().equals("PARTIAL"));
	}

	/** The role a title names: its last word once aliases are applied, such as "engineer" in "Software Engineer". */
	private static String role(Set<String> words) {
		String last = null;
		for (String word : words) last = word;
		return last;
	}

	public static boolean related(Family a, Family b) {
		return a == b || RELATED.getOrDefault(a, Set.of()).contains(b) || RELATED.getOrDefault(b, Set.of()).contains(a);
	}

	private static boolean any(Set<String> words, String... options) {
		return Arrays.stream(options).anyMatch(words::contains);
	}

	private static Map.Entry<Pattern, String> rule(String regex, String replacement) {
		return Map.entry(Pattern.compile(regex), replacement);
	}
}
