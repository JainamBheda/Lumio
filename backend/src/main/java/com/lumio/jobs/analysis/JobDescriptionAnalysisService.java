package com.lumio.jobs.analysis;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.lumio.common.matching.DegreeLevel;
import com.lumio.common.matching.JobRequirements;
import com.lumio.common.matching.JobRequirements.Importance;
import com.lumio.common.skills.SkillCatalog;

/**
 * Conservative, deterministic extraction. A fact needs a phrase that supports it,
 * and text in a listing is only ever data, never an instruction.
 */
@Service
public class JobDescriptionAnalysisService {

	public static final String VERSION = "job-analysis-v6";

	/** Titles that lead people or a function; not the person such a leader is assisted by, or their office. */
	private static final Pattern LEADERSHIP = Pattern.compile(
			"(?i)(?<!\\bto )(?<!\\bto the )\\b(team leader|head|director|chief|vice president|[ase]?vp)\\b(?!['’]s|\\s+office)");

	/** Managers of an area or of other managers, and architects of systems. */
	private static final Pattern SENIOR_ROLE = Pattern.compile("(?i)\\b(?:(?:engineering|general|group product) manager"
			+ "|(?:area|zonal|national|regional|cluster|state)\\s+(?:\\p{L}+\\s+){0,2}manager"
			+ "|(?:solutions?|software|enterprise|cloud|data|security|technical|systems?) architect)\\b");

	/** "SDE-II", "Engineer 3": the number is a level unless it counts years. */
	private static final Pattern NUMBERED = Pattern.compile(
			"(?i)\\b(?:sde|swe|sdet|mts|engineer|developer|programmer|analyst|scientist|designer)\\s*[-–,(]?\\s*(ii|iii|iv|v|[2-5])\\b"
					+ "(?!\\s*(?:\\+|[-–]\\s*\\d|to\\s+\\d|years?|yrs?))");

	/** "Lead" as a sales lead and "staff" as in staff nurse name the work, not a level. */
	private static final Pattern NOT_A_LEVEL = Pattern.compile(
			"(?i)\\b(?:lead\\s+(?:gen|generation|generator|conversion|qualification|nurturing|management)|staff\\s+(?:nurse|accountant))\\b");

	private static final int MAX_CHARACTERS = 100_000;
	private static final int CACHE_ENTRIES = 5_000;

	private static final Pattern YEARS = Pattern.compile(
			"(?i)(?<![\\d.])(\\d{1,2})(?:\\s*\\+)?(?:\\s*(?:-|–|to)\\s*(\\d{1,2}))?\\s*\\+?\\s*(?:years?|yrs?)\\b"
					+ "(?!['’]?\\s*(?:ago|old|of age|bond|contract|degree|course|program|warranty))");
	private static final Pattern EXPERIENCE_WORD = Pattern.compile("(?i)\\b(experience|exp)\\b");
	private static final Pattern ADDRESSED_TO_CANDIDATE = Pattern.compile(
			"(?i)\\b(you|your|candidates?|applicants?|requires?|required|must|need(?:ed|s)?|looking for|seek(?:ing)?|minimum|at least|should)\\b");
	private static final Pattern COMPANY_HISTORY = Pattern.compile(
			"(?i)\\b(we|we've|our|founded|established|company|combined|collective|history|serving|since)\\b");
	/** Wording after a number of years that makes it a measure of the candidate's background. */
	private static final Pattern WORKED_YEARS = Pattern.compile(
			"(?i)\\b(?:years?|yrs?)\\b\\s*(?:of\\s+)?(?:in|with|working|building|developing|designing|programming|coding)\\b"
					+ "|\\b(?:minimum|at least)\\b[^.]{0,20}\\d");
	private static final Pattern ALTERNATIVE = Pattern.compile("(?i)\\bor\\b[^.]{0,80}\\d+\\s*\\+?\\s*(?:years?|yrs?)");
	private static final Pattern OPEN_TO_FRESHERS = Pattern.compile(
			"(?i)\\bfreshers?\\b[^.]{0,30}\\b(welcome|apply|eligible)\\b|\\bopen to freshers\\b"
					+ "|\\bno (?:prior |previous |work )?experience (?:is )?(?:required|needed|necessary)\\b");
	private static final Pattern GRADUATION_CUE = Pattern.compile(
			"(?i)\\b(batch(?:es)?|graduat\\w*|pass(?:ing)?[- ]?outs?|class of|year of passing|passing year)\\b");
	private static final Pattern YEAR_OR_RANGE = Pattern.compile("\\b(20[1-4]\\d)(?:\\s*(?:-|–|to)\\s*(20[1-4]\\d))?\\b");
	private static final Pattern ONWARDS = Pattern.compile("(?i)\\b(onwards?|or later|and later|or after|and after)\\b");
	private static final Pattern PREFERRED_CUE = Pattern.compile(
			"(?i)\\b(preferred|preferably|nice[- ]to[- ]have|good[- ]to[- ]have|a plus|is a bonus|bonus points?|desirable|an advantage)\\b");
	private static final Pattern REQUIRED_CUE = Pattern.compile(
			"(?i)\\b(must|required|requires|mandatory|essential|you(?:'ll)? need|need to have|should have)\\b");
	private static final Pattern NEGATED = Pattern.compile("(?i)\\b(not|no)\\b[^.]{0,30}\\b(required|necessary|needed|mandatory)\\b");
	private static final Pattern SALARY = Pattern.compile(
			"(?i)(?:₹|INR\\s*)\\s*[\\d,.]+(?:\\s*(?:-|–|to)\\s*(?:₹|INR\\s*)?[\\d,.]+)?(?:\\s*(?:per annum|per year|/year|LPA|lakhs?|PA)\\b)?"
					+ "|(?:USD\\s*|\\$)\\s*[\\d,]+(?:\\s*(?:-|–|to)\\s*(?:USD\\s*|\\$)?[\\d,]+)?(?:\\s*(?:per annum|per year|/year))?"
					+ "|\\b\\d{1,2}(?:\\.\\d)?(?:\\s*(?:-|–|to)\\s*\\d{1,2}(?:\\.\\d)?)?\\s*LPA\\b");
	private static final Pattern BULLET = Pattern.compile("^\\s*(?:[•●▪◦*–—-]|\\d+[.)])\\s*(.+)$");
	private static final Pattern HEADING = Pattern.compile(
			"(?i)^\\s*(requirements?|qualifications?|minimum qualifications|must[- ]haves?|required skills|eligibility(?: criteria)?|what you(?:'ll)? need|what we(?:'re| are) looking for|you have|you bring|who you are"
					+ "|preferred(?: qualifications| skills)?|nice[- ]to[- ]haves?|good[- ]to[- ]haves?|bonus(?: points)?|desirable"
					+ "|responsibilities|key responsibilities|what you(?:'ll| will) do|your role|the role"
					+ "|about(?: us| the company)?|benefits|perks|why join(?: us)?|what we offer)\\s*(?::|$)");
	/** A whole short line that introduces a section, as real boards word them. */
	private static final Pattern PREFERRED_LINE = Pattern.compile(
			"(?i)^(nice[- ]to[- ]haves?|good[- ]to[- ]haves?|preferred|bonus|desirable|brownie points|even better)\\b.*");
	private static final Pattern RESPONSIBILITY_LINE = Pattern.compile(
			"(?i)^((key |core |main |your )?(responsibilities|duties)|essential functions|your role|the role|roles? and responsibilities"
					+ "|what (you(?:'ll| will) (do|be doing|get to do|drive|own)|will you do))\\b.*");
	private static final Pattern REQUIRED_LINE = Pattern.compile(
			"(?i)^(((minimum|basic|required|essential|key|technical) )?(requirements?|qualifications?|skills)|must[- ]haves?"
					+ "|what (you(?:'ll| will) (need|bring)|we(?:'re| are) looking for|you bring)|who you are|you should apply if"
					+ "|experience and qualifications|eligibility)\\b.*");
	private static final Pattern OTHER_LINE = Pattern.compile(
			"(?i)^(about|benefits|perks|why (join|us)|what we offer|what success looks like|our (culture|values))\\b.*");
	private static final List<String> FIELDS = List.of("computer science", "information technology", "software",
			"computer engineering", "electronics", "electrical", "mechanical", "civil", "commerce", "finance",
			"business", "marketing", "statistics", "mathematics", "design", "economics");

	private enum Section { NONE, REQUIRED, PREFERRED, RESPONSIBILITIES, OTHER }

	private record Sentence(String text, Section section) { }

	private final Map<String, Analysis> cache = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Analysis> eldest) {
			return size() > CACHE_ENTRIES;
		}
	});

	/** Results are cached by listing content and schema version. */
	public Analysis analyze(String title, String location, String employmentType, String description) {
		// Boards often use curly apostrophes in headings such as "What you'll need".
		String text = description == null ? "" : description.substring(0, Math.min(description.length(), MAX_CHARACTERS))
				.replace('\u2019', '\'');
		String key = hash(VERSION + '\u0000' + title + '\u0000' + location + '\u0000' + employmentType + '\u0000' + text);
		Analysis cached = cache.get(key);
		if (cached == null) {
			cached = extract(title == null ? "" : title, location, employmentType, text);
			cache.put(key, cached);
		}
		return cached;
	}

	private Analysis extract(String title, String location, String employmentType, String text) {
		List<Sentence> sentences = sentences(text);
		Map<String, SkillFact> skills = new LinkedHashMap<>();
		for (Sentence sentence : sentences) {
			Importance importance = importance(sentence);
			for (String skill : SkillCatalog.find(sentence.text())) {
				SkillFact current = skills.get(skill);
				// REQUIRED outranks PREFERRED, which outranks a bare mention.
				if (current == null || importance.ordinal() < current.importance().ordinal()) {
					skills.put(skill, new SkillFact(skill, importance, clip(sentence.text())));
				}
			}
		}
		Matcher salaryMatch = SALARY.matcher(text);
		Fact salary = salaryMatch.find()
				? new Fact(salaryMatch.group().strip(), snippet(text, salaryMatch.start(), salaryMatch.group().length()), 0.95)
				: null;
		String roleFamily = firstWord(title, List.of("software", "data", "quality assurance", "qa", "cloud", "product",
				"finance", "marketing", "operations", "design"));
		String seniority = seniority(title);
		return new Analysis(VERSION,
				roleFamily == null ? null : new Fact(roleFamily, title, 0.7),
				seniority == null ? null : new Fact(seniority, title, 0.7),
				experience(title, sentences),
				graduation(sentences),
				facts(skills, Importance.REQUIRED),
				facts(skills, Importance.PREFERRED),
				facts(skills, Importance.MENTIONED),
				responsibilities(text),
				education(sentences),
				location == null || location.isBlank() ? null : new Fact(location, "Source listing location", 1.0),
				employmentType == null || employmentType.equals("UNKNOWN") ? null
						: new Fact(employmentType, "Source listing employment type", 1.0),
				salary);
	}

	/** Splits into sentences and remembers which section heading each one sits under. */
	private static List<Sentence> sentences(String text) {
		List<Sentence> result = new ArrayList<>();
		Section section = Section.NONE;
		for (String line : text.split("\\R")) {
			Section introduced = headingLine(line);
			if (introduced != null) {
				section = introduced;
				continue;
			}
			for (String part : line.split("(?<=[.!?;])\\s+")) {
				String value = part.strip();
				Matcher heading = HEADING.matcher(value);
				if (heading.find()) {
					section = section(heading.group(1));
					value = value.substring(heading.end()).strip();
				}
				if (!value.isEmpty()) result.add(new Sentence(value, section));
			}
		}
		return result;
	}

	private static Section headingLine(String line) {
		String value = line.strip();
		if (value.length() > 70 || value.split("\\s+").length > 9 || value.matches("(?s).*[.!?]$") || BULLET.matcher(value).matches()) {
			return null;
		}
		// "Skills: Java, SQL" is a sentence with content, handled by the inline pattern.
		if (value.matches("[^:]*:\\s*\\S.*")) return null;
		if (PREFERRED_LINE.matcher(value).matches()) return Section.PREFERRED;
		if (RESPONSIBILITY_LINE.matcher(value).matches()) return Section.RESPONSIBILITIES;
		if (REQUIRED_LINE.matcher(value).matches()) return Section.REQUIRED;
		return OTHER_LINE.matcher(value).matches() ? Section.OTHER : null;
	}

	private static Section section(String heading) {
		String key = heading.toLowerCase(Locale.ROOT);
		if (key.startsWith("preferred") || key.contains("to") && key.contains("have") && !key.startsWith("must")
				|| key.startsWith("bonus") || key.startsWith("desirable")) return Section.PREFERRED;
		if (key.contains("responsibilit") || key.contains("do") && key.startsWith("what") || key.endsWith("role")) {
			return Section.RESPONSIBILITIES;
		}
		if (key.startsWith("about") || key.startsWith("benefit") || key.startsWith("perk") || key.startsWith("why")
				|| key.contains("offer")) return Section.OTHER;
		return Section.REQUIRED;
	}

	private static Importance importance(Sentence sentence) {
		if (NEGATED.matcher(sentence.text()).find()) return Importance.MENTIONED;
		// The wording of the sentence outranks the heading it sits under.
		if (PREFERRED_CUE.matcher(sentence.text()).find()) return Importance.PREFERRED;
		if (REQUIRED_CUE.matcher(sentence.text()).find()) return Importance.REQUIRED;
		if (sentence.section() == Section.PREFERRED) return Importance.PREFERRED;
		return sentence.section() == Section.REQUIRED ? Importance.REQUIRED : Importance.MENTIONED;
	}

	/** Years stated in the description or, when it states none, in the title ("Product Management | Exp: 5-8 yrs"). */
	private static Experience experience(String title, List<Sentence> sentences) {
		Experience described = experience(sentences);
		if (described != null) return described;
		Matcher matcher = YEARS.matcher(title);
		if (!matcher.find() || Integer.parseInt(matcher.group(1)) > 30) return null;
		return new Experience(Integer.parseInt(matcher.group(1)),
				matcher.group(2) == null ? null : Integer.parseInt(matcher.group(2)), true, clip(title), 0.85);
	}

	private static Experience experience(List<Sentence> sentences) {
		Experience decisive = null;
		for (Sentence sentence : sentences) {
			String text = sentence.text();
			if (OPEN_TO_FRESHERS.matcher(text).find()) return new Experience(0, null, true, clip(text), 0.9);
			if (sentence.section() == Section.OTHER) continue;
			boolean toCandidate = ADDRESSED_TO_CANDIDATE.matcher(text).find();
			if (!toCandidate && COMPANY_HISTORY.matcher(text).find()) continue;
			// A bare number of years is not enough: it must read as the candidate's background.
			if (sentence.section() != Section.REQUIRED && sentence.section() != Section.PREFERRED
					&& !EXPERIENCE_WORD.matcher(text).find() && !(toCandidate && WORKED_YEARS.matcher(text).find())) continue;
			Experience inSentence = null;
			Matcher matcher = YEARS.matcher(text);
			while (matcher.find()) {
				int minimum = Integer.parseInt(matcher.group(1));
				if (minimum > 30) continue;
				Integer maximum = matcher.group(2) == null ? null : Integer.parseInt(matcher.group(2));
				boolean mandatory = importance(sentence) != Importance.PREFERRED;
				Experience found = new Experience(minimum, maximum, mandatory, clip(text), 0.85);
				// Within a sentence, "5+ years, including 2 in X" needs five; "3 years or 1 with a Master's" needs one.
				boolean alternatives = ALTERNATIVE.matcher(text).find();
				if (inSentence == null || (alternatives ? minimum < inSentence.minimumYears()
						: minimum > inSentence.minimumYears())) {
					inSentence = found;
				}
			}
			// Every mandatory sentence must be met, so the highest one decides.
			if (inSentence != null && (decisive == null || (inSentence.mandatory() && !decisive.mandatory())
					|| (inSentence.mandatory() == decisive.mandatory()
							&& inSentence.minimumYears() > decisive.minimumYears()))) {
				decisive = inSentence;
			}
		}
		return decisive;
	}

	private static Graduation graduation(List<Sentence> sentences) {
		Set<Integer> years = new TreeSet<>();
		Integer from = null;
		String evidence = null;
		for (Sentence sentence : sentences) {
			String text = sentence.text();
			if (!GRADUATION_CUE.matcher(text).find()) continue;
			Matcher matcher = YEAR_OR_RANGE.matcher(text);
			while (matcher.find()) {
				int first = Integer.parseInt(matcher.group(1));
				int last = matcher.group(2) == null ? first : Integer.parseInt(matcher.group(2));
				if (last < first || last - first > 10) continue;
				if (ONWARDS.matcher(text).find()) from = from == null ? first : Math.min(from, first);
				for (int year = first; year <= last; year++) years.add(year);
				evidence = clip(text);
			}
		}
		return evidence == null ? null : new Graduation(List.copyOf(years), from, evidence);
	}

	private static Education education(List<Sentence> sentences) {
		for (Sentence sentence : sentences) {
			var level = DegreeLevel.lowestIn(sentence.text());
			if (level.isEmpty() || sentence.section() == Section.OTHER) continue;
			String lower = sentence.text().toLowerCase(Locale.ROOT);
			List<String> fields = FIELDS.stream().filter(lower::contains).toList();
			return new Education(level.get().name(), fields, importance(sentence) == Importance.REQUIRED,
					lower.contains("equivalent"), clip(sentence.text()), 0.8);
		}
		return null;
	}

	private static List<Fact> responsibilities(String text) {
		List<Fact> result = new ArrayList<>();
		Section section = Section.NONE;
		for (String line : text.split("\\R")) {
			Section introduced = headingLine(line);
			if (introduced != null) section = introduced;
			Matcher heading = HEADING.matcher(line.strip());
			if (heading.find()) section = section(heading.group(1));
			Matcher bullet = BULLET.matcher(line);
			if (!bullet.matches() || (section != Section.NONE && section != Section.RESPONSIBILITIES)) continue;
			String value = bullet.group(1).strip();
			if (value.length() >= 18 && value.length() <= 500 && result.size() < 10) {
				result.add(new Fact(value, value, section == Section.RESPONSIBILITIES ? 0.85 : 0.65));
			}
		}
		return List.copyOf(result);
	}

	private static List<Fact> facts(Map<String, SkillFact> skills, Importance importance) {
		return skills.values().stream().filter(skill -> skill.importance() == importance)
				.map(skill -> new Fact(skill.name(), skill.evidence(), importance == Importance.MENTIONED ? 0.65 : 0.85))
				.toList();
	}

	/** The level a title states, if any. "Manager" comes last: it says the least about level. */
	private static String seniority(String fullTitle) {
		String title = NOT_A_LEVEL.matcher(fullTitle).replaceAll(" ");
		String word = firstWord(title, List.of("intern", "internship", "trainee", "fresher", "graduate", "entry level",
				"entry-level", "junior", "senior", "staff", "lead", "principal"));
		if (word != null) return word;
		if (firstWord(title, List.of("sr")) != null) return "senior";
		if (firstWord(title, List.of("jr")) != null) return "junior";
		Matcher leadership = LEADERSHIP.matcher(title);
		if (leadership.find()) return leadership.group().toLowerCase(Locale.ROOT);
		Matcher seniorRole = SENIOR_ROLE.matcher(title);
		if (seniorRole.find()) return seniorRole.group().toLowerCase(Locale.ROOT);
		Matcher numbered = NUMBERED.matcher(title);
		if (numbered.find()) return Set.of("2", "ii").contains(numbered.group(1).toLowerCase(Locale.ROOT)) ? "level 2" : "level 3";
		return firstWord(title, List.of("manager"));
	}

	private static String firstWord(String title, List<String> candidates) {
		String lower = title.toLowerCase(Locale.ROOT);
		return candidates.stream().filter(value -> Pattern.compile("\\b" + Pattern.quote(value) + "\\b").matcher(lower).find())
				.findFirst().orElse(null);
	}

	private static String clip(String value) {
		return value.length() <= 240 ? value : value.substring(0, 240) + "…";
	}

	private static String snippet(String text, int start, int length) {
		int from = Math.max(0, start - 70);
		int to = Math.min(text.length(), start + length + 100);
		return text.substring(from, to).replaceAll("\\s+", " ").strip();
	}

	private static String hash(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
		}
	}

	private record SkillFact(String name, Importance importance, String evidence) { }

	public record Fact(String value, String evidence, double confidence) { }

	public record Experience(Integer minimumYears, Integer maximumYears, boolean mandatory, String evidence,
			double confidence) { }

	public record Graduation(List<Integer> years, Integer fromYear, String evidence) { }

	public record Education(String value, List<String> fields, boolean mandatory, boolean equivalentAccepted,
			String evidence, double confidence) { }

	public record Analysis(String schemaVersion, Fact roleFamily, Fact seniority, Experience experience,
			Graduation graduation, List<Fact> requiredSkills, List<Fact> preferredSkills, List<Fact> mentionedSkills,
			List<Fact> responsibilities, Education education, Fact location, Fact employmentType, Fact salary) {

		/** The structured requirements that matching compares against a candidate. */
		public JobRequirements requirements(String title, String jobLocation, String workMode, String type,
				String description) {
			List<JobRequirements.Skill> skills = new ArrayList<>();
			Set<String> seen = new LinkedHashSet<>();
			requiredSkills.forEach(f -> { if (seen.add(f.value())) skills.add(new JobRequirements.Skill(f.value(), Importance.REQUIRED, f.evidence())); });
			preferredSkills.forEach(f -> { if (seen.add(f.value())) skills.add(new JobRequirements.Skill(f.value(), Importance.PREFERRED, f.evidence())); });
			mentionedSkills.forEach(f -> { if (seen.add(f.value())) skills.add(new JobRequirements.Skill(f.value(), Importance.MENTIONED, f.evidence())); });
			return new JobRequirements(title, jobLocation, workMode, type,
					experience == null ? null : new JobRequirements.Experience(experience.minimumYears(), experience.maximumYears(), experience.mandatory(), experience.evidence()),
					graduation == null ? null : new JobRequirements.Graduation(Set.copyOf(graduation.years()), graduation.fromYear(), graduation.evidence()),
					education == null ? null : new JobRequirements.Education(DegreeLevel.valueOf(education.value()), Set.copyOf(education.fields()), education.mandatory(), education.equivalentAccepted(), education.evidence()),
					List.copyOf(skills), description == null ? "" : description);
		}
	}
}
