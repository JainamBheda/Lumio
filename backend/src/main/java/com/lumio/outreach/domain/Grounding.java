package com.lumio.outreach.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.lumio.common.skills.SkillCatalog;

/**
 * Checks an email against {@link OutreachFacts}: every figure, skill, organisation, achievement and amount of
 * experience it states must come from the candidate's confirmed facts or the listing sentence it quotes. Applied to
 * model output before it is shown, and to templates in tests. Returns the reasons in plain words; empty means it passed.
 */
public final class Grounding {

	private static final Pattern PLACEHOLDER = Pattern.compile("\\[[^\\]\\n]{1,80}\\]|\\{\\{|\\}\\}|<[A-Za-z][A-Za-z ]{1,30}>");
	private static final Pattern CONTACT = Pattern.compile("(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}|https?://|www\\.");
	private static final Pattern RELATIONSHIP = Pattern.compile("(?i)\\b(as (we )?discussed|we (have )?met|met you|"
			+ "worked together|you may remember|mutual (friend|connection)|referred me|recommended me|told me about|"
			+ "our (call|conversation|chat))\\b");
	/** "We haven't worked together" is the opposite of claiming to know someone. */
	private static final Pattern NOT_ACQUAINTED = Pattern.compile("(?i)\\b(?:haven['’]t|have not|have never|['’]ve never)"
			+ " (?:actually |yet )?(?:met|worked together)\\b");
	/** Ways to claim a person at the employer already knows the candidate, which Lumio can't know. */
	private static final Pattern ACQUAINTANCE = Pattern.compile("(?i)\\b(fellow (alum\\w*|student|graduate)|as an? alum\\w*|"
			+ "we (both|share|studied)|(former|old|ex-?) ?(colleague|classmate|teammate)|(reconnect|catch(ing)? up) with you|"
			+ "been a while|you (may |might )?(remember|recall)|since we)\\b");
	private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");
	private static final Pattern EXPERIENCE = Pattern.compile("(?i)\\b(\\d+)\\+?\\s*(years?|months?)\\s+of\\s+(?:[a-z-]+\\s+){0,2}"
			+ "experience");
	private static final Pattern ACHIEVEMENT = Pattern.compile("(?i)\\b(increased|reduced|improved|cut|grew|boosted|saved|"
			+ "led|managed|mentored|won|awarded|award|ranked|promoted|certified|certification|published|patent(ed)?|"
			+ "top \\d+|first place|winner)\\b");
	/**
	 * A capitalised name after at/with/for/from/joined; dots only inside a word (B.Tech, Node.js), never across sentences.
	 * "I" is not part of a name: "At Infosys I built".
	 */
	private static final String NAME_WORD = "(?!I\\b)[A-Z][\\w&'’-]*(?:\\.[\\w&'’-]+)*";
	private static final Pattern ORGANISATION = Pattern.compile("(?:\\b(?i:at|with|for|from|joined)[ \\t]+)(" + NAME_WORD
			+ "(?:[ \\t]+(?:" + NAME_WORD + "|of|&)){0,4})");
	private static final Pattern SENTENCES = Pattern.compile("(?<=[.!?:])\\s+|\\n+");
	private static final Pattern BULLET = Pattern.compile("(?m)^\\s*[-•*]\\s+\\S");
	private static final Set<String> CALENDAR = Set.of("January", "February", "March", "April", "May", "June", "July",
			"August", "September", "October", "November", "December", "Monday", "Tuesday", "Wednesday", "Thursday",
			"Friday", "Saturday", "Sunday", "I");
	private static final Set<String> STOP = Set.of("that", "this", "with", "from", "have", "your", "their", "about",
			"which", "were", "will", "would", "there", "into", "than", "then", "them", "they", "what", "when", "where",
			"while", "also", "more", "most", "over", "some", "such", "very", "work", "worked", "working");

	public List<String> problems(EmailStyle style, OutreachFacts facts, String subject, String body) {
		List<String> problems = check(style.minWords(), style.maxWords(), facts, subject, body);
		if (style == EmailStyle.THREE_WINS && DraftText.words(body) >= 10) {
			long bullets = BULLET.matcher(body).results().count();
			if (bullets < 2 || bullets > 4) problems.add("It didn't use the Three wins format.");
		}
		return problems;
	}

	/**
	 * A referral request, without the greeting and the link Lumio adds: the same rules, and it may not claim the two
	 * people know each other.
	 */
	public List<String> referralProblems(OutreachFacts facts, String subject, String body) {
		List<String> problems = check(ReferralTemplates.MIN_WORDS, ReferralTemplates.MAX_WORDS, facts, subject, body);
		if (body != null && ACQUAINTANCE.matcher(body).find()) problems.add("It claimed you know each other.");
		return problems;
	}

	private static List<String> check(int minWords, int maxWords, OutreachFacts facts, String subject, String body) {
		List<String> problems = new ArrayList<>();
		if (body == null || DraftText.words(body) < 10) {
			problems.add("The draft was empty.");
			return problems;
		}
		String all = (subject == null ? "" : subject + "\n") + body;
		// Quoted listing sentences are checked as the listing's words, not the candidate's claims.
		String claims = facts.observation() == null ? all : all.replace(facts.observation(), " ");
		for (String duty : facts.duties()) claims = claims.replace(duty, " ");

		if (PLACEHOLDER.matcher(all).find()) problems.add("It left a placeholder to fill in.");
		int words = DraftText.words(body);
		if (words > maxWords + 30) problems.add("It was too long for this style.");
		if (words < minWords - 30) problems.add("It was too short for this style.");
		if (CONTACT.matcher(all).find()) problems.add("It included contact details or links.");
		if (RELATIONSHIP.matcher(NOT_ACQUAINTED.matcher(claims).replaceAll(" ")).find()) {
			problems.add("It claimed a relationship or a referral.");
		}

		List<String> statements = facts.statements();
		String corpus = String.join("\n", statements);
		List<String> sentences = List.of(SENTENCES.split(claims));
		figures(problems, sentences, facts, corpus);
		experience(problems, claims, facts);
		skills(problems, claims, facts, corpus);
		achievements(problems, List.of(SENTENCES.split(withoutTheRole(claims, facts))), facts);
		organisations(problems, claims, corpus);
		if (saysTheyWorkedThere(sentences, facts)) problems.add("It said you have worked at this employer.");
		return problems;
	}

	/** Each figure must be in the facts; one from a result must be used in a sentence about that result. */
	private static void figures(List<String> problems, List<String> sentences, OutreachFacts facts, String corpus) {
		Set<String> known = numbers(corpus);
		for (String sentence : sentences) {
			Matcher number = NUMBER.matcher(sentence);
			while (number.find()) {
				String value = number.group();
				if (!known.contains(value)) {
					problems.add("It included a figure that isn't in your details.");
					return;
				}
				List<String> sources = facts.done().stream()
						.filter(text -> numbers(text).contains(value)).toList();
				boolean onlyInWins = !sources.isEmpty() && !numbers(String.join("\n", nonWinStatements(facts))).contains(value);
				if (onlyInWins && sources.stream().noneMatch(source -> shareWords(sentence, source, 1))) {
					problems.add("It used a figure from your details in a different claim.");
					return;
				}
			}
		}
	}

	private static void experience(List<String> problems, String text, OutreachFacts facts) {
		Matcher claim = EXPERIENCE.matcher(text);
		while (claim.find()) {
			String stated = claim.group(1) + " " + claim.group(2).toLowerCase(Locale.ROOT);
			String known = facts.experienceText();
			if (known == null || !normalisePlural(stated).equals(normalisePlural(known))) {
				problems.add("It stated an amount of experience that differs from your profile.");
				return;
			}
		}
	}

	private static void skills(List<String> problems, String text, OutreachFacts facts, String corpus) {
		Set<String> allowed = new HashSet<>();
		facts.skills().forEach(skill -> allowed.add(SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT)));
		SkillCatalog.find(corpus).forEach(skill -> allowed.add(skill.toLowerCase(Locale.ROOT)));
		// A confirmed "Embedded C" is one skill; its last word is not a claim to know C.
		String named = text;
		for (String skill : facts.skills()) {
			if (!skill.strip().contains(" ")) continue;
			named = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(skill.strip()) + "(?![\\p{L}\\p{N}+#])",
					Pattern.CASE_INSENSITIVE).matcher(named).replaceAll("this");
		}
		List<String> found = SkillCatalog.find(named).stream().map(skill -> skill.toLowerCase(Locale.ROOT)).toList();
		// "Spring" inside "Spring Boot" is the same mention, not a second skill.
		boolean unconfirmed = found.stream().anyMatch(skill -> !allowed.contains(skill) && found.stream()
				.noneMatch(other -> !other.equals(skill) && allowed.contains(other) && other.contains(skill)));
		if (unconfirmed) problems.add("It mentioned a skill you haven't confirmed.");
	}

	/**
	 * A "Certified Lab Scientist" role is the employer's wording, not a certificate the candidate claims, unless the
	 * sentence says the candidate is one.
	 */
	private static String withoutTheRole(String text, OutreachFacts facts) {
		if (facts.jobTitle() == null || facts.jobTitle().isBlank()) return text;
		return Pattern.compile("(?<!\\b(?i:am|['’]m|as|was|been) (?i:an? )?)" + Pattern.quote(facts.jobTitle())).matcher(text)
				.replaceAll("role");
	}

	/** "At Northwind Labs, I built" in an email to Northwind Labs, from someone who has never worked there. */
	private static boolean saysTheyWorkedThere(List<String> sentences, OutreachFacts facts) {
		String company = facts.company();
		if (company == null || company.isBlank() || facts.employers().stream().anyMatch(company::equalsIgnoreCase)
				|| facts.wins().stream().anyMatch(win -> company.equalsIgnoreCase(win.place()))
				|| facts.places().stream().anyMatch(place -> company.equalsIgnoreCase(place.name()))) return false;
		String name = Pattern.quote(company);
		Pattern claim = Pattern.compile("^(?:[-•*]\\s+)?(?:(?i:while|during my (?:time|internship)|in my (?:role|time)) )?(?i:at) " + name
				+ ",? I (?!would|could|can|will|hope|want|am\\b)|\\bI (?:have |previously )?(?:worked|interned|trained) (?:at|for|with) "
				+ name);
		return sentences.stream().anyMatch(sentence -> claim.matcher(sentence).find());
	}

	/** A sentence claiming a result must share words with one of the candidate's confirmed results. */
	private static void achievements(List<String> problems, List<String> sentences, OutreachFacts facts) {
		List<String> results = new ArrayList<>(facts.done());
		results.addAll(facts.roles());
		for (String sentence : sentences) {
			if (!ACHIEVEMENT.matcher(sentence).find()) continue;
			if (results.stream().noneMatch(result -> shareWords(sentence, result, 2))) {
				problems.add("It claimed an achievement that isn't in your details.");
				return;
			}
		}
	}

	/** Names after "at", "with", "for", "from" or "joined" must be in the facts (employer, school, project, skill...). */
	private static void organisations(List<String> problems, String text, String corpus) {
		String known = corpus.toLowerCase(Locale.ROOT);
		Matcher name = ORGANISATION.matcher(text);
		while (name.find()) {
			String found = name.group(1).replaceAll("(\\s+(of|&))+$", "").replaceAll("[.'’,]+$", "").strip();
			if (found.isEmpty() || CALENDAR.contains(found.split("\\s+")[0])) continue;
			if (!known.contains(found.toLowerCase(Locale.ROOT))) {
				problems.add("It named an organisation that isn't in your details.");
				return;
			}
		}
	}

	private static List<String> nonWinStatements(OutreachFacts facts) {
		Set<String> wins = new HashSet<>(facts.done());
		return facts.statements().stream().filter(statement -> !wins.contains(statement)).toList();
	}

	private static Set<String> numbers(String text) {
		Set<String> found = new LinkedHashSet<>();
		Matcher matcher = NUMBER.matcher(text);
		while (matcher.find()) found.add(matcher.group());
		return found;
	}

	/** Whether two texts share at least {@code needed} content words (four letters or more, not common words). */
	private static boolean shareWords(String a, String b, int needed) {
		Set<String> left = contentWords(a);
		int shared = 0;
		for (String word : contentWords(b)) {
			if (left.contains(word) && ++shared >= needed) return true;
		}
		return false;
	}

	private static Set<String> contentWords(String text) {
		Set<String> words = new HashSet<>();
		for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
			if (word.length() >= 4 && !STOP.contains(word)) words.add(word);
		}
		return words;
	}

	private static String normalisePlural(String value) {
		return value.replace("years", "year").replace("months", "month");
	}
}
