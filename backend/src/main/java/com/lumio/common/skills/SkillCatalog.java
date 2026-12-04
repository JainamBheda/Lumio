package com.lumio.common.skills;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One vocabulary of skill names for job descriptions and candidate facts.
 *
 * <p>Matching is whole-word. Names that are also ordinary English words count only
 * when written with their capital and used like a skill, for example inside a list.
 */
public final class SkillCatalog {

	private static final Map<String, List<String>> SKILLS = new LinkedHashMap<>();
	private static final Map<String, String> BY_ALIAS = new LinkedHashMap<>();
	private static final Set<String> AMBIGUOUS = Set.of("C", "Go", "Rust", "Swift", "Excel", "Express", "Spring", "REST");

	static {
		add("Java"); add("Python"); add("C"); add("C++"); add("C#"); add("JavaScript", "JS"); add("TypeScript");
		add("Go", "Golang"); add("Rust"); add("Kotlin"); add("Swift"); add("PHP"); add("Ruby");
		add("SQL"); add("HTML", "HTML5"); add("CSS", "CSS3"); add("React", "React.js", "ReactJS");
		add("Next.js", "NextJS"); add("Angular"); add("Vue", "Vue.js", "VueJS"); add("Node.js", "NodeJS");
		add("Spring Boot", "SpringBoot"); add("Spring", "Spring Framework"); add("Django"); add("Flask");
		add("FastAPI"); add(".NET", "ASP.NET"); add("Express", "Express.js", "ExpressJS");
		add("PostgreSQL", "Postgres"); add("MySQL"); add("MongoDB"); add("Redis"); add("Oracle"); add("SQLite");
		add("Docker"); add("Kubernetes"); add("AWS", "Amazon Web Services"); add("Azure"); add("GCP", "Google Cloud");
		add("Terraform"); add("Jenkins"); add("Git"); add("GitHub"); add("Linux"); add("Kafka"); add("RabbitMQ");
		add("GraphQL"); add("REST", "REST API", "REST APIs", "RESTful"); add("Machine Learning");
		add("TensorFlow"); add("PyTorch"); add("Pandas"); add("NumPy"); add("Power BI", "PowerBI"); add("Tableau");
		add("Figma"); add("Excel", "MS Excel", "Microsoft Excel"); add("Agile");
	}

	private SkillCatalog() {
	}

	/** The catalog spelling of a skill name, or the trimmed name when it is not listed. */
	public static String canonical(String name) {
		String trimmed = name == null ? "" : name.strip();
		return BY_ALIAS.getOrDefault(trimmed.toLowerCase(Locale.ROOT), trimmed);
	}

	/** Catalog skills named in a piece of text, in catalog order. */
	public static List<String> find(String text) {
		List<String> found = new ArrayList<>();
		if (text == null || text.isBlank()) return found;
		SKILLS.forEach((skill, aliases) -> {
			if (aliases.stream().anyMatch(alias -> locate(text, alias).isPresent())) found.add(skill);
		});
		return found;
	}

	/** Position of a whole-word mention of one name, if any. */
	public static Optional<Integer> locate(String text, String name) {
		if (text == null || name == null || name.isBlank()) return Optional.empty();
		boolean ambiguous = AMBIGUOUS.contains(name);
		String boundaryAfter = ambiguous ? "(?![\\p{L}\\p{N}+#&'-]|\\.\\p{L})" : "(?![\\p{L}\\p{N}+#]|\\.\\p{L})";
		Pattern pattern = Pattern.compile("(?<![\\p{L}\\p{N}+#.&-])" + Pattern.quote(name) + boundaryAfter,
				ambiguous ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
		Matcher matcher = pattern.matcher(text);
		while (matcher.find()) {
			if (!ambiguous || usedAsSkill(text, matcher.start(), matcher.end())) return Optional.of(matcher.start());
		}
		return Optional.empty();
	}

	private static boolean usedAsSkill(String text, int start, int end) {
		String before = text.substring(Math.max(0, start - 24), start).toLowerCase(Locale.ROOT);
		String after = text.substring(end, Math.min(text.length(), end + 16)).toLowerCase(Locale.ROOT);
		return before.matches("(?s).*([,/(:|•]\\s*|\\b(and|or|in|with|using|of|advanced)\\s+)$")
				|| after.matches("(?s)^(\\s*[,/)|]|\\s+(programming|developer|language|framework|apis?)\\b).*");
	}

	private static void add(String canonical, String... aliases) {
		List<String> names = new ArrayList<>();
		names.add(canonical);
		names.addAll(List.of(aliases));
		SKILLS.put(canonical, List.copyOf(names));
		names.forEach(name -> BY_ALIAS.put(name.toLowerCase(Locale.ROOT), canonical));
	}
}
