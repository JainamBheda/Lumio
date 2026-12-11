package com.lumio.profile.domain;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.lumio.common.skills.SkillCatalog;

/**
 * Months of experience read from the dates of confirmed resume entries.
 *
 * <p>Overlapping entries are counted once. Internships are counted apart from other roles. An entry
 * without a readable start and end date is left out and counted as undated, never guessed. Dates use the
 * formats the resume review accepts: {@code 2024}, {@code 2024-03}, {@code Mar 2024} and {@code Present}.
 * A year with no month starts in January; as an end it closes at the start of that year, which
 * undercounts rather than overcounts.
 */
public final class ExperienceCalculator {

	public record Entry(String title, String employmentType, String startDate, String endDate, List<String> skills) { }

	/**
	 * {@code professionalMonths} excludes internships. {@code skillMonths} counts every dated entry that
	 * names the skill, internships included, keyed by the catalog spelling.
	 */
	public record Result(int professionalMonths, int internshipMonths, Map<String, Integer> skillMonths,
			int datedEntries, int undatedEntries) {

		public static Result none() {
			return new Result(0, 0, Map.of(), 0, 0);
		}
	}

	private static final Pattern YEAR = Pattern.compile("^((?:19|20)\\d{2})$");
	private static final Pattern YEAR_MONTH = Pattern.compile("^((?:19|20)\\d{2})-(0[1-9]|1[0-2])$");
	private static final Pattern MONTH_YEAR = Pattern.compile("^([A-Za-z]{3,9})\\.? ((?:19|20)\\d{2})$");
	private static final Pattern CURRENT = Pattern.compile("(?i)^(present|current|now|ongoing|till date|to date)$");
	private static final Pattern INTERNSHIP = Pattern.compile("(?i)\\b(intern|internship|trainee|apprentice|apprenticeship)\\b");
	private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep",
			"oct", "nov", "dec");

	/** Half-open range of months, [start, end). */
	private record Span(int start, int end) { }

	public Result calculate(List<Entry> entries, YearMonth today) {
		int now = index(today) + 1;
		List<Span> professional = new ArrayList<>();
		List<Span> internships = new ArrayList<>();
		Map<String, List<Span>> bySkill = new LinkedHashMap<>();
		Map<String, String> skillNames = new LinkedHashMap<>();
		int dated = 0;
		int undated = 0;
		for (Entry entry : entries) {
			Span span = span(entry.startDate(), entry.endDate(), now);
			if (span == null) {
				undated++;
				continue;
			}
			dated++;
			boolean internship = matches(INTERNSHIP, entry.employmentType()) || matches(INTERNSHIP, entry.title());
			(internship ? internships : professional).add(span);
			for (String skill : entry.skills() == null ? List.<String>of() : entry.skills()) {
				String name = SkillCatalog.canonical(skill);
				if (name.isBlank()) continue;
				String key = name.toLowerCase(Locale.ROOT);
				skillNames.putIfAbsent(key, name);
				bySkill.computeIfAbsent(key, k -> new ArrayList<>()).add(span);
			}
		}
		Map<String, Integer> skillMonths = new LinkedHashMap<>();
		bySkill.forEach((key, spans) -> skillMonths.put(skillNames.get(key), months(spans)));
		return new Result(months(professional), months(internships), Map.copyOf(skillMonths), dated, undated);
	}

	/** Null when the entry cannot be placed in time. */
	private static Span span(String startText, String endText, int now) {
		Integer start = start(startText);
		Integer end = end(endText, now);
		if (start == null || end == null || start >= now) return null;
		end = Math.min(end, now);
		if (end <= start) end = start + 1;
		return new Span(start, end);
	}

	private static Integer start(String text) {
		if (text == null || text.isBlank()) return null;
		String value = text.strip();
		Matcher year = YEAR.matcher(value);
		if (year.matches()) return Integer.parseInt(year.group(1)) * 12;
		return monthIndex(value);
	}

	/** Exclusive end month. */
	private static Integer end(String text, int now) {
		if (text == null || text.isBlank()) return null;
		String value = text.strip();
		if (CURRENT.matcher(value).matches()) return now;
		Matcher year = YEAR.matcher(value);
		if (year.matches()) return Integer.parseInt(year.group(1)) * 12;
		Integer month = monthIndex(value);
		return month == null ? null : month + 1;
	}

	private static Integer monthIndex(String value) {
		Matcher numeric = YEAR_MONTH.matcher(value);
		if (numeric.matches()) return Integer.parseInt(numeric.group(1)) * 12 + Integer.parseInt(numeric.group(2)) - 1;
		Matcher named = MONTH_YEAR.matcher(value);
		if (!named.matches()) return null;
		int month = MONTHS.indexOf(named.group(1).substring(0, 3).toLowerCase(Locale.ROOT));
		if (month < 0) return null;
		return Integer.parseInt(named.group(2)) * 12 + month;
	}

	private static int index(YearMonth month) {
		return month.getYear() * 12 + month.getMonthValue() - 1;
	}

	/** Total months covered, counting overlaps once. */
	private static int months(List<Span> spans) {
		List<Span> sorted = new ArrayList<>(spans);
		sorted.sort(Comparator.comparingInt(Span::start));
		int total = 0;
		int coveredUntil = Integer.MIN_VALUE;
		for (Span span : sorted) {
			int from = Math.max(span.start(), coveredUntil);
			if (span.end() > from) total += span.end() - from;
			coveredUntil = Math.max(coveredUntil, span.end());
		}
		return total;
	}

	private static boolean matches(Pattern pattern, String value) {
		return value != null && pattern.matcher(value).find();
	}
}
