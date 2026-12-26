package com.lumio.outreach.domain;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.lumio.common.skills.SkillCatalog;

/** Reads what a styled email may quote from a job listing. */
public final class ListingReader {

	private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?])\\s+(?=[A-Z\"“])");
	private static final Pattern NOT_ABOUT_THE_TEAM = Pattern.compile("(?i)equal opportunity|discriminat|accommodat|"
			+ "background check|e-verify|apply|application|salary|compensation|benefit|visa|sponsor|recruit|agency|"
			+ "privacy|cookie|fraud|scam");
	/** Requirements and notes that some listings put among the duties. */
	private static final Pattern NOT_A_DUTY = Pattern.compile("(?i)^(we|we['’]re|you|you['’]ll|you['’]re|our|the|this|a|an|"
			+ "minimum|bachelor\\w*|master\\w*|degree|strong|good|excellent|proven|ability|knowledge|familiarity|proficien\\w*|"
			+ "experience\\w*|hands-on|prior|must|understanding|passion\\w*)\\b|\\byears?\\b|[.!?] ");
	private static final Pattern UNSAFE = Pattern.compile("@|https?://|www\\.|[\\[\\]{}<>|]");

	private ListingReader() {
	}

	/**
	 * A sentence in which the listing describes the employer or its team: one that starts with the employer's name,
	 * "We", "We're", "Our" or "At &lt;employer&gt;". Quoted as written; null when there is none. Hiring boilerplate
	 * (equal opportunity, benefits, how to apply) is skipped.
	 */
	public static String observation(String company, String description) {
		if (description == null || description.isBlank()) return null;
		String name = company == null ? "" : company.strip().replaceAll("\\s*\\(.*\\)$", "").toLowerCase(Locale.ROOT);
		String firstWord = name.isEmpty() ? "" : name.split("\\s+")[0];
		for (String line : description.split("\\R")) {
			String clean = line.strip().replaceFirst("^[-*•·\\u2022]+\\s*", "").replaceAll("\\s+", " ");
			for (String sentence : SENTENCE_END.split(clean)) {
				String candidate = sentence.strip();
				if (usable(candidate) && aboutTheEmployer(candidate, name, firstWord)) {
					return candidate.matches(".*[.!?]$") ? candidate : candidate + ".";
				}
			}
		}
		return null;
	}

	/**
	 * Up to {@code limit} lines of the listing's duties that an email can quote, as written without a closing full stop.
	 * Lines that name one of the candidate's skills come first; headings, notes about the employer and hiring
	 * boilerplate are skipped.
	 */
	public static List<String> duties(List<String> lines, List<String> skills, int limit) {
		Set<String> mine = new HashSet<>();
		skills.forEach(skill -> mine.add(SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT)));
		List<String> usable = lines.stream().map(line -> line.strip().replaceAll("\\s+", " ").replaceFirst("[.;,]+$", ""))
				.filter(ListingReader::quotableDuty).distinct().toList();
		return usable.stream().sorted(Comparator.comparingLong((String line) -> -SkillCatalog.find(line).stream()
				.filter(skill -> mine.contains(skill.toLowerCase(Locale.ROOT))).count())).limit(limit).toList();
	}

	private static boolean quotableDuty(String line) {
		int words = DraftText.words(line);
		return words >= 5 && words <= 26 && line.length() <= 200 && Character.isUpperCase(line.charAt(0))
				&& !line.contains(":") && !line.contains("\"") && !line.contains("“") && !UNSAFE.matcher(line).find()
				&& !NOT_ABOUT_THE_TEAM.matcher(line).find() && !NOT_A_DUTY.matcher(line).find();
	}

	private static boolean usable(String sentence) {
		int words = DraftText.words(sentence);
		return sentence.length() >= 30 && sentence.length() <= 220 && words >= 6 && words <= 40
				&& !UNSAFE.matcher(sentence).find() && !NOT_ABOUT_THE_TEAM.matcher(sentence).find()
				&& !sentence.endsWith(":") && !sentence.endsWith("?");
	}

	private static boolean aboutTheEmployer(String sentence, String name, String firstWord) {
		String lower = sentence.toLowerCase(Locale.ROOT);
		if (lower.startsWith("we ") || lower.startsWith("we're ") || lower.startsWith("we’re ") || lower.startsWith("our ")) {
			return true;
		}
		if (name.isEmpty()) return false;
		return lower.startsWith(name + " ") || (firstWord.length() >= 4 && lower.startsWith(firstWord + " "))
				|| lower.startsWith("at " + name) || (firstWord.length() >= 4 && lower.startsWith("at " + firstWord));
	}
}
