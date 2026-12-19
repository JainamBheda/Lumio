package com.lumio.outreach.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import com.lumio.common.skills.SkillCatalog;

/**
 * Asks someone who works at the employer for a referral, from {@link OutreachFacts} alone, with no model. It gives the
 * reader what a referral needs: the role, the listing, who the candidate is, and their results that fit the listing
 * best. Lumio doesn't know who the candidate will write to, so the name stays as {@code [Name]} and nothing claims the
 * two know each other.
 */
public final class ReferralTemplates {

	public static final String GREETING = "Hi [Name],";
	/** Words in the body, greeting and sign-off included; the listing's address isn't counted. */
	static final int MIN_WORDS = 60;
	static final int MAX_WORDS = 170;
	private static final int MAX_RESULTS = 2;
	private static final int MAX_URL = 500;

	/** The request without its listing link; see {@link #withListing}. */
	public DraftText write(OutreachFacts facts) {
		List<String> reasons = reasons(facts);
		String body = body(facts, reasons);
		// Results are the candidate's own words and can be long: the least relevant goes first.
		while (reasons.size() > 1 && DraftText.words(body) > MAX_WORDS) {
			reasons.remove(reasons.size() - 1);
			body = body(facts, reasons);
		}
		return new DraftText(subject(facts), body);
	}

	public static String subject(OutreachFacts facts) {
		return "Referral request: " + facts.jobTitle() + " at " + facts.company();
	}

	/**
	 * Adds the listing's address above the sign-off, so the reader can open it and refer the right role. Anything but a
	 * web address is left out.
	 */
	public static String withListing(String body, String url) {
		String address = url == null ? "" : url.strip();
		if (address.length() > MAX_URL || !address.matches("(?i)https?://\\S+")) return body;
		String line = "The listing: " + address;
		int signOff = body.lastIndexOf("\n\n");
		return signOff < 0 ? body + "\n\n" + line : body.substring(0, signOff) + "\n\n" + line + body.substring(signOff);
	}

	private static String body(OutreachFacts f, List<String> reasons) {
		List<String> paragraphs = new ArrayList<>();
		paragraphs.add(GREETING);
		String who = introduction(f);
		if (!who.isEmpty()) paragraphs.add(who);
		paragraphs.add("I'm applying for the " + f.jobTitle() + " role at " + f.company()
				+ ", and I'm writing to ask whether you would be open to referring me.");
		if (reasons.size() == 1) paragraphs.add(reasons.get(0));
		else if (!reasons.isEmpty()) {
			paragraphs.add("Why I think I'm a good match:\n" + reasons.stream().map(reason -> "- " + reason)
					.collect(Collectors.joining("\n")));
		}
		paragraphs.add("I can send you my CV and a short summary to paste into a referral form. If you'd rather not refer me, "
				+ "that's completely fine, and thank you for reading this.");
		paragraphs.add(present(f.candidateName()) ? "Best regards,\n" + f.candidateName() : "Best regards");
		return String.join("\n\n", paragraphs);
	}

	private static String introduction(OutreachFacts f) {
		String clause = StyledTemplates.degreeClause(f);
		String who = present(f.candidateName()) ? "I'm " + f.candidateName() + (clause.isEmpty() ? "." : ", " + clause + ".")
				: clause.isEmpty() ? "" : "I'm " + clause + ".";
		String experience = StyledTemplates.experience(f).orElse("");
		return (who + " " + experience).strip();
	}

	/** The skills the listing asks for that the candidate has, then the results that show them. */
	private static List<String> reasons(OutreachFacts f) {
		List<String> reasons = new ArrayList<>();
		if (!f.matchedSkills().isEmpty()) {
			reasons.add("I work with " + StyledTemplates.join(f.matchedSkills().stream().limit(4).toList())
					+ ", which the listing asks for.");
		}
		else if (!f.skills().isEmpty()) {
			reasons.add("I work with " + StyledTemplates.join(f.skills().stream().limit(4).toList()) + ".");
		}
		List<OutreachFacts.Win> results = relevant(f);
		results.forEach(win -> reasons.add(StyledTemplates.winSentence(win, "")));
		if (results.isEmpty() && !f.projects().isEmpty()) {
			reasons.add("My project " + f.projects().get(0) + " is something I can walk you through.");
		}
		return reasons;
	}

	/** Results that name the most skills the listing asks for come first; otherwise their order is kept. */
	static List<OutreachFacts.Win> relevant(OutreachFacts f) {
		Set<String> asked = f.matchedSkills().stream().map(ReferralTemplates::key).collect(Collectors.toSet());
		return f.wins().stream().sorted(Comparator.comparingLong((OutreachFacts.Win win) -> SkillCatalog.find(win.text()).stream()
				.map(ReferralTemplates::key).filter(asked::contains).count()).reversed()).limit(MAX_RESULTS).toList();
	}

	private static String key(String skill) {
		return SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT);
	}

	private static boolean present(String value) {
		return value != null && !value.isBlank();
	}
}
