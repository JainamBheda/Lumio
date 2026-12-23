package com.lumio.resume.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.lumio.common.skills.SkillCatalog;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeReviewData;

/**
 * Suggests small wording fixes for the candidate to accept one by one. The rules are fixed and no AI is used: they tidy
 * what is written and never add a fact, a number, a skill or a stronger claim. Nothing is changed here.
 */
public final class CvPolisher {

	/**
	 * One change to one value. {@code field} is null for the skills list; {@code item} is null when the field is not a
	 * list. An empty {@code after} means the value is a repeat and can go.
	 */
	public record Suggestion(String section, int index, String field, Integer item, String before, String after,
			List<String> reasons) { }

	private record Rule(String reason, UnaryOperator<String> change) { }

	private static final Map<String, String> DONE = Map.ofEntries(Map.entry("developing", "Developed"),
			Map.entry("designing", "Designed"), Map.entry("building", "Built"), Map.entry("creating", "Created"),
			Map.entry("writing", "Wrote"), Map.entry("testing", "Tested"), Map.entry("maintaining", "Maintained"),
			Map.entry("managing", "Managed"), Map.entry("implementing", "Implemented"), Map.entry("reviewing", "Reviewed"),
			Map.entry("preparing", "Prepared"), Map.entry("handling", "Handled"), Map.entry("deploying", "Deployed"),
			Map.entry("documenting", "Documented"), Map.entry("coordinating", "Coordinated"), Map.entry("analysing", "Analysed"),
			Map.entry("analyzing", "Analyzed"), Map.entry("organising", "Organised"), Map.entry("organizing", "Organized"));
	private static final Pattern RESPONSIBLE = Pattern.compile("(?i)^(?:I was |was )?responsible for (\\p{L}+)\\b(?! and\\b|,| or\\b)");
	private static final Pattern FIRST_PERSON = Pattern.compile("^I (?=\\p{Ll}+ed\\b|built\\b|led\\b|wrote\\b|made\\b|ran\\b)");
	private static final Pattern SUCCESSFULLY = Pattern.compile("(?i)^successfully (?=\\p{L}+ed\\b|built\\b|led\\b|wrote\\b|made\\b|ran\\b)");
	private static final Pattern SMALL_START = Pattern.compile("^(?:[a-z]{3,}ed|built|led|wrote|made|ran)\\b(?![./_-])");
	private static final Pattern YEAR_MONTH = Pattern.compile("(\\d{4})-(0[1-9]|1[0-2])");
	private static final Pattern LONG_MONTH = Pattern.compile("(\\p{L}{3})\\p{L}* (\\d{4})");
	private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
	/** Names people often write in the wrong case. Only ones that are never an ordinary word. */
	private static final List<String> CASED = List.of("JavaScript", "TypeScript", "GitHub", "GitLab", "MySQL", "PostgreSQL",
			"MongoDB", "GraphQL", "Node.js", "FastAPI", "RabbitMQ", "TensorFlow", "PyTorch", "NumPy");
	private static final Map<Pattern, String> SPELLINGS = spellings();

	private static final List<Rule> SENTENCE = List.of(
			new Rule("Removes extra spaces", text -> text.replaceAll("\\s{2,}", " ").replaceAll(" +([,;])(?=\\s)", "$1")),
			new Rule("Uses simpler words", CvPolisher::simpler),
			new Rule("Writes technology names the usual way", CvPolisher::spelled));
	private static final List<Rule> POINT = List.of(
			new Rule("Starts with what you did", CvPolisher::action),
			new Rule("Starts with a capital letter", CvPolisher::capital));

	private CvPolisher() {
	}

	public static List<Suggestion> suggest(ResumeReviewData data) {
		List<Suggestion> found = new ArrayList<>();
		if (data.identity() != null) add(found, "identity", 0, "summary", null, data.identity().summary(), SENTENCE);

		List<String> allPoints = new ArrayList<>();
		list(data.experience()).forEach(job -> {
			if (job == null) return;
			allPoints.addAll(list(job.responsibilities()));
			allPoints.addAll(list(job.accomplishments()));
		});
		list(data.projects()).forEach(project -> {
			if (project != null) allPoints.addAll(list(project.contributions()));
		});
		Rule ending = ending(allPoints);

		for (int at = 0; at < list(data.experience()).size(); at++) {
			var job = data.experience().get(at);
			if (job == null) continue;
			Set<String> seen = new HashSet<>();
			points(found, "experience", at, "responsibilities", job.responsibilities(), ending, seen);
			points(found, "experience", at, "accomplishments", job.accomplishments(), ending, seen);
		}
		for (int at = 0; at < list(data.projects()).size(); at++) {
			var project = data.projects().get(at);
			if (project == null) continue;
			add(found, "projects", at, "description", null, project.description(), SENTENCE);
			points(found, "projects", at, "contributions", project.contributions(), ending, new HashSet<>());
		}
		skills(found, list(data.skills()));
		dates(found, data);
		return found;
	}

	private static void points(List<Suggestion> found, String section, int index, String field, List<String> values, Rule ending,
			Set<String> seen) {
		List<Rule> rules = new ArrayList<>(SENTENCE);
		rules.addAll(POINT);
		if (ending != null) rules.add(ending);
		for (int item = 0; item < list(values).size(); item++) {
			String value = values.get(item);
			if (value == null || value.isBlank()) continue;
			if (seen.add(value.strip().toLowerCase(Locale.ROOT))) add(found, section, index, field, item, value, rules);
			else found.add(new Suggestion(section, index, field, item, value, "", List.of("Removes a repeated point")));
		}
	}

	private static void add(List<Suggestion> found, String section, int index, String field, Integer item, String value, List<Rule> rules) {
		if (value == null || value.isBlank()) return;
		String text = value;
		List<String> reasons = new ArrayList<>();
		for (Rule rule : rules) {
			String next = rule.change().apply(text);
			if (!next.equals(text)) reasons.add(rule.reason());
			text = next;
		}
		if (!text.equals(value) && text.length() <= 1000) {
			found.add(new Suggestion(section, index, field, item, value, text, List.copyOf(reasons)));
		}
	}

	private static void skills(List<Suggestion> found, List<String> skills) {
		Set<String> seen = new HashSet<>();
		for (int at = 0; at < skills.size(); at++) {
			String skill = skills.get(at);
			if (skill == null || skill.isBlank()) continue;
			String usual = SkillCatalog.canonical(skill);
			if (!seen.add(usual.toLowerCase(Locale.ROOT))) {
				found.add(new Suggestion("skills", at, null, null, skill, "", List.of("Removes a repeated skill")));
			}
			// Only the case and punctuation: "ReactJS" is as good a name as "React", but "Javascript" is a slip.
			else if (!usual.equals(skill.strip()) && letters(usual).equals(letters(skill))) {
				found.add(new Suggestion("skills", at, null, null, skill, usual, List.of("Writes technology names the usual way")));
			}
		}
	}

	/** When dates are written in several ways, suggests "Jun 2024" for all of them. A year alone stays a year. */
	private static void dates(List<Suggestion> found, ResumeReviewData data) {
		List<Suggestion> changes = new ArrayList<>();
		Set<String> shapes = new HashSet<>();
		for (int at = 0; at < list(data.education()).size(); at++) {
			var study = data.education().get(at);
			if (study == null) continue;
			date(changes, shapes, "education", at, "startDate", study.startDate());
			date(changes, shapes, "education", at, "endDate", study.endDate());
		}
		for (int at = 0; at < list(data.experience()).size(); at++) {
			var job = data.experience().get(at);
			if (job == null) continue;
			date(changes, shapes, "experience", at, "startDate", job.startDate());
			date(changes, shapes, "experience", at, "endDate", job.endDate());
		}
		if (shapes.size() > 1) found.addAll(changes);
	}

	private static void date(List<Suggestion> changes, Set<String> shapes, String section, int index, String field, String value) {
		if (value == null) return;
		String text = value.strip();
		Matcher numeric = YEAR_MONTH.matcher(text);
		Matcher named = LONG_MONTH.matcher(text);
		String usual;
		if (numeric.matches()) {
			shapes.add("number");
			usual = MONTHS[Integer.parseInt(numeric.group(2)) - 1] + " " + numeric.group(1);
		}
		else if (named.matches() && List.of(MONTHS).contains(named.group(1))) {
			usual = named.group(1) + " " + named.group(2);
			shapes.add(usual.equals(text) ? "short" : "long");
		}
		else {
			return;
		}
		if (!usual.equals(text)) changes.add(new Suggestion(section, index, field, null, value, usual, List.of("Writes every date the same way")));
	}

	/** Points should all end with a full stop or none should; the smaller group follows the larger. */
	private static Rule ending(List<String> points) {
		List<String> written = points.stream().filter(point -> point != null && !point.isBlank()).map(String::strip).toList();
		long stopped = written.stream().filter(CvPolisher::stopped).count();
		if (stopped == 0 || stopped == written.size()) return null;
		return stopped * 2 > written.size()
				? new Rule("Ends points the same way", text -> text.strip().matches("(?s).*[\\p{L}\\p{N}%)+]$") ? text.strip() + "." : text)
				: new Rule("Ends points the same way", text -> stopped(text.strip()) ? text.strip().substring(0, text.strip().length() - 1) : text);
	}

	private static boolean stopped(String text) {
		return text.endsWith(".") && !text.endsWith("..") && !text.matches("(?is).*\\b(?:etc|inc|ltd|co|pvt|corp|e\\.g|i\\.e|\\p{L})\\.$");
	}

	private static String action(String text) {
		Matcher responsible = RESPONSIBLE.matcher(text);
		if (responsible.find()) {
			String done = DONE.get(responsible.group(1).toLowerCase(Locale.ROOT));
			// "Responsible for testing and deploying" would need every verb changed, so it is left alone.
			if (done != null && !text.substring(responsible.end()).matches("(?is).*\\b(?:and|or|,) \\p{L}+ing\\b.*")) {
				return done + text.substring(responsible.end());
			}
			return text;
		}
		for (Pattern opener : List.of(FIRST_PERSON, SUCCESSFULLY)) {
			Matcher matcher = opener.matcher(text);
			if (matcher.find()) return upper(text.substring(matcher.end()));
		}
		return text;
	}

	private static String capital(String text) {
		return SMALL_START.matcher(text).find() ? upper(text) : text;
	}

	private static String simpler(String text) {
		return text.replaceAll("\\bin order to\\b", "to").replaceAll("\\bIn order to\\b", "To")
				.replaceAll("\\butili[sz]ed\\b", "used").replaceAll("\\bUtili[sz]ed\\b", "Used")
				.replaceAll("\\butili[sz]ing\\b", "using").replaceAll("\\bUtili[sz]ing\\b", "Using")
				.replaceAll("\\bdue to the fact that\\b", "because");
	}

	private static String spelled(String text) {
		String result = text;
		for (var spelling : SPELLINGS.entrySet()) {
			result = spelling.getKey().matcher(result).replaceAll(Matcher.quoteReplacement(spelling.getValue()));
		}
		return result;
	}

	/** Whole words only, and never part of an address, a path, a file name or a package name. */
	private static Map<Pattern, String> spellings() {
		Map<Pattern, String> patterns = new LinkedHashMap<>();
		for (String name : CASED) {
			String letters = name.equals("Node.js") ? "node\\.?js" : Pattern.quote(name);
			patterns.put(Pattern.compile("(?i)(?<![\\w./@-])" + letters + "(?![\\w/@-]|\\.\\w)"), name);
		}
		return Collections.unmodifiableMap(patterns);
	}

	private static String upper(String text) {
		return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
	}

	private static String letters(String text) {
		return text.toLowerCase(Locale.ROOT).replaceAll("[\\s.\\-_]", "");
	}

	private static <T> List<T> list(List<T> values) {
		return values == null ? List.of() : values;
	}
}
