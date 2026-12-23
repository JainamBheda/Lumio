package com.lumio.outreach.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import com.lumio.outreach.domain.OutreachFacts;

/**
 * What a referral request needs besides being true, which {@code Grounding} checks: the role, the employer, a clear ask,
 * evidence, a CV on offer and an easy way to say no, without pleading or flattery. The reasons are in
 * {@code docs/referral-emails.md}. It scores test drafts only; it can't tell whether a person would say yes.
 */
final class ReferralRubric {

	private static final Pattern ASK = Pattern.compile("(?i)\\b(refer(ring)? me|(for|consider) a referral|a referral from you)\\b");
	private static final Pattern WAY_OUT = Pattern.compile("(?i)(completely|totally|perfectly) (fine|okay|understand)"
			+ "|no (problem|pressure|worries|obligation)|(rather|prefer) not|understand (if|completely)|, I understand"
			+ "|feel free to (ignore|say no|decline)|not comfortable");
	private static final Pattern CV = Pattern.compile("(?i)\\b(CV|resume|résumé)\\b");
	private static final Pattern PRESSURE = Pattern.compile("(?i)\\b(urgent(ly)?|asap|as soon as possible|desperate(ly)?|beg|"
			+ "need this job|any (job|role|opening|vacancy)|last chance|only hope|do the needful|positive (reply|response))\\b");
	private static final Pattern FLATTERY = Pattern.compile("(?i)\\b(esteemed|dream (job|company|role)|passionate|"
			+ "highly motivated|hard-?working|perfect (fit|candidate|match)|huge fan|amazing|incredible|prestigious|"
			+ "finds you well|honou?red|privileged)\\b");

	private ReferralRubric() {
	}

	/** What the request is missing, in plain words; empty means it has everything. */
	static List<String> misses(OutreachFacts facts, String body) {
		String text = body.replace('’', '\'');
		// The employer's own words may hold anything; only the candidate's words are judged for tone.
		String own = text.replace(facts.jobTitle(), " ").replace(facts.company(), " ");
		if (facts.observation() != null) own = own.replace(facts.observation(), " ");
		// A degree "in Microbiology" introduces the candidate; it isn't evidence of the skill.
		String proof = facts.fieldOfStudy() == null ? own : own.replace(facts.fieldOfStudy(), " ");
		List<String> misses = new ArrayList<>();
		if (!text.contains(facts.jobTitle())) misses.add("It doesn't name the role.");
		if (!text.contains(facts.company())) misses.add("It doesn't name the employer.");
		if (!ASK.matcher(own).find()) misses.add("It doesn't ask for a referral.");
		boolean anyToGive = !(facts.skills().isEmpty() && facts.projects().isEmpty() && facts.wins().isEmpty());
		if (anyToGive && !evidence(facts, proof)) misses.add("It gives no evidence from the candidate's details.");
		if (!CV.matcher(own).find()) misses.add("It doesn't offer a CV.");
		if (!WAY_OUT.matcher(own).find()) misses.add("It gives no easy way to say no.");
		if (PRESSURE.matcher(own).find()) misses.add("It uses pressure or pleading.");
		if (FLATTERY.matcher(own).find()) misses.add("It uses flattery or a cliché.");
		if (own.contains("!")) misses.add("It has an exclamation mark.");
		return misses;
	}

	/** A skill or project by name, or a figure from a result: something the reader could ask about. */
	private static boolean evidence(OutreachFacts facts, String text) {
		String lower = text.toLowerCase(Locale.ROOT);
		List<String> named = new ArrayList<>(facts.skills());
		named.addAll(facts.projects());
		if (named.stream().anyMatch(name -> Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(name.toLowerCase(Locale.ROOT))
				+ "(?![\\p{L}\\p{N}])").matcher(lower).find())) return true;
		return facts.wins().stream().flatMap(win -> Pattern.compile("\\d[\\d,.]*").matcher(win.text()).results())
				.anyMatch(figure -> text.contains(figure.group()));
	}
}
