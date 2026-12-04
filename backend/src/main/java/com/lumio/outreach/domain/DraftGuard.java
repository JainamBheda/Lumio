package com.lumio.outreach.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.lumio.common.skills.SkillCatalog;

/** Rejects model output that states anything the supplied facts do not support. */
public final class DraftGuard {

	private static final Pattern CONTACT = Pattern.compile("(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}|https?://|www\\.");
	private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");
	private static final Pattern UNSUPPORTED_CLAIM = Pattern.compile("(?i)\\b(as (we )?discussed|we (have )?met|met you|"
			+ "worked together|you may remember|mutual (friend|connection)|referred me|recommended me|award(ed|-winning)?|"
			+ "certified|certification|years? of (professional |work )?experience|increased|reduced|led a team|promoted|"
			+ "top performer)\\b");

	/** Reasons to reject the text; empty when it is acceptable. */
	public List<String> problems(DraftType type, DraftFacts facts, String text) {
		List<String> problems = new ArrayList<>();
		if (text == null || text.isBlank() || text.length() < 20) {
			problems.add("The draft was empty.");
			return problems;
		}
		if (text.length() > type.maxCharacters()) problems.add("The draft was too long.");
		if (CONTACT.matcher(text).find()) problems.add("It included contact details.");
		if (UNSUPPORTED_CLAIM.matcher(text).find()) problems.add("It claimed a relationship or achievement.");

		String supplied = String.join(" ", facts.jobTitle(), facts.company(), String.valueOf(facts.graduationYear()),
				String.valueOf(facts.degree()), String.join(" ", facts.projects()), String.join(" ", facts.skills()));
		Matcher number = NUMBER.matcher(text);
		while (number.find()) {
			if (!supplied.contains(number.group())) {
				problems.add("It included a figure that is not in your details.");
				break;
			}
		}
		Set<String> allowed = facts.skills().stream().map(s -> SkillCatalog.canonical(s).toLowerCase(Locale.ROOT))
				.collect(Collectors.toSet());
		SkillCatalog.find(facts.jobTitle()).forEach(s -> allowed.add(s.toLowerCase(Locale.ROOT)));
		if (SkillCatalog.find(text).stream().anyMatch(s -> !allowed.contains(s.toLowerCase(Locale.ROOT)))) {
			problems.add("It mentioned a skill you have not confirmed.");
		}
		return problems;
	}
}
