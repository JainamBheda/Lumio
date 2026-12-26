package com.lumio.common.skills;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
	private static final Map<String, Pattern> PATTERNS = new ConcurrentHashMap<>();
	/** Scoring asks about the same few candidate skills once per listing, so recent answers are kept. */
	private static final int REMEMBERED = 4_096;
	private static final int SHORT_TEXT = 200;
	private static final Map<String, Pattern> OTHER_PATTERNS = bounded();
	private static final Map<String, Boolean> NAMES_A_SKILL = bounded();
	private static final Set<String> AMBIGUOUS = Set.of("C", "Go", "Rust", "Swift", "Excel", "Express", "Spring", "REST",
			"Spark", "Snowflake", "Bootstrap", "Tally", "Helm", "Looker", "Unity");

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
		// Languages and frameworks
		add("Scala"); add("Dart"); add("Objective-C"); add("MATLAB"); add("Perl"); add("Bash", "Shell Scripting");
		add("Redux"); add("jQuery"); add("Bootstrap"); add("Tailwind CSS", "Tailwind", "TailwindCSS"); add("Svelte");
		add("NestJS", "Nest.js"); add("Laravel"); add("Ruby on Rails"); add("Hibernate"); add("Microservices");
		add("gRPC"); add("WebSockets", "WebSocket");
		// Mobile
		add("React Native"); add("Flutter"); add("Android"); add("iOS"); add("SwiftUI"); add("Jetpack Compose");
		// Data and analytics
		add("Spark", "Apache Spark", "PySpark"); add("Hadoop"); add("Airflow", "Apache Airflow"); add("dbt");
		add("Snowflake"); add("BigQuery"); add("Redshift"); add("ETL"); add("Data Analysis");
		add("Data Visualization", "Data Visualisation"); add("Statistics"); add("Looker"); add("Google Sheets");
		add("Elasticsearch"); add("Cassandra"); add("DynamoDB"); add("Firebase"); add("Supabase");
		add("Google Analytics"); add("Data Science");
		// Machine learning and AI
		add("Deep Learning"); add("NLP", "Natural Language Processing"); add("Computer Vision");
		add("scikit-learn", "sklearn"); add("Keras"); add("LLM", "LLMs", "Large Language Models");
		add("Generative AI", "GenAI"); add("LangChain"); add("Hugging Face", "HuggingFace"); add("OpenCV");
		// Cloud, DevOps and operations
		add("CI/CD"); add("GitHub Actions"); add("GitLab"); add("Ansible"); add("Prometheus"); add("Grafana");
		add("Nginx"); add("Helm"); add("Serverless"); add("Unix");
		// Testing
		add("Selenium"); add("Cypress"); add("Playwright"); add("JUnit"); add("Jest"); add("pytest");
		add("Postman"); add("Appium"); add("JMeter"); add("Manual Testing");
		add("Test Automation", "Automation Testing"); add("API Testing");
		// Design and product
		add("Adobe XD"); add("Photoshop", "Adobe Photoshop"); add("Illustrator", "Adobe Illustrator");
		add("UX Design", "UI/UX", "UX"); add("User Research"); add("Wireframing"); add("Product Management");
		add("Jira"); add("Confluence"); add("Scrum"); add("Kanban");
		// Business, security, hardware and other fields common in Indian listings
		add("SEO"); add("Digital Marketing"); add("Salesforce"); add("SAP"); add("Tally", "Tally ERP");
		add("Cybersecurity", "Cyber Security"); add("Penetration Testing"); add("Blockchain"); add("IoT");
		add("Embedded Systems", "Embedded C"); add("Verilog"); add("VLSI"); add("AutoCAD"); add("SolidWorks");
		add("Unity"); add("Arduino");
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

	/** Whether a text names any catalog skill: the same answer as {@code !find(text).isEmpty()}. */
	public static boolean namesASkill(String text) {
		if (text == null || text.isBlank()) return false;
		if (text.length() > SHORT_TEXT) return !find(text).isEmpty();
		Boolean known = NAMES_A_SKILL.get(text);
		if (known == null) {
			known = SKILLS.values().stream().flatMap(List::stream).anyMatch(alias -> locate(text, alias).isPresent());
			NAMES_A_SKILL.put(text, known);
		}
		return known;
	}

	/** Position of a whole-word mention of one name, if any. */
	public static Optional<Integer> locate(String text, String name) {
		if (text == null || name == null || name.isBlank()) return Optional.empty();
		boolean ambiguous = AMBIGUOUS.contains(name);
		// Catalog names are compiled once; other names (a candidate's own skills) are kept while recently used.
		Pattern pattern = BY_ALIAS.containsKey(name.toLowerCase(Locale.ROOT))
				? PATTERNS.computeIfAbsent(name, SkillCatalog::compile) : otherPattern(name);
		Matcher matcher = pattern.matcher(text);
		while (matcher.find()) {
			if (!ambiguous || usedAsSkill(text, matcher.start(), matcher.end())) return Optional.of(matcher.start());
		}
		return Optional.empty();
	}

	/**
	 * Whether a text names a skill: the same answer as {@link #locate}, much faster for comparing one listing with many
	 * names. {@code lowerText} is the text in lower case.
	 */
	public static boolean names(String text, String lowerText, String name) {
		// Names that are also ordinary words need their exact capitals and the words around them.
		return AMBIGUOUS.contains(name) ? locate(text, name).isPresent() : mentions(lowerText, name.toLowerCase(Locale.ROOT));
	}

	/** Whether a text holds a name as a whole word. Both must be lower case already. */
	static boolean mentions(String lowerText, String lowerName) {
		if (lowerName.isBlank()) return false;
		for (int at = lowerText.indexOf(lowerName); at >= 0; at = lowerText.indexOf(lowerName, at + 1)) {
			int end = at + lowerName.length();
			boolean startsWord = at == 0 || !joins(lowerText.codePointBefore(at), "+#.&-");
			boolean endsWord = end == lowerText.length() || !joins(lowerText.codePointAt(end), "+#")
					&& !(lowerText.charAt(end) == '.' && end + 1 < lowerText.length()
							&& Character.isLetter(lowerText.codePointAt(end + 1)));
			if (startsWord && endsWord) return true;
		}
		return false;
	}

	/** Letters, numbers (Unicode N, as in the patterns) and the given signs continue a word. */
	private static boolean joins(int c, String signs) {
		if (c < 128) return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || signs.indexOf(c) >= 0;
		int type = Character.getType(c);
		return Character.isLetter(c) || type == Character.DECIMAL_DIGIT_NUMBER || type == Character.LETTER_NUMBER
				|| type == Character.OTHER_NUMBER;
	}

	private static Pattern otherPattern(String name) {
		if (name.length() > SHORT_TEXT) return compile(name);
		Pattern pattern = OTHER_PATTERNS.get(name);
		if (pattern == null) {
			pattern = compile(name);
			OTHER_PATTERNS.put(name, pattern);
		}
		return pattern;
	}

	private static <V> Map<String, V> bounded() {
		return Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
				return size() > REMEMBERED;
			}
		});
	}

	private static Pattern compile(String name) {
		boolean ambiguous = AMBIGUOUS.contains(name);
		String boundaryAfter = ambiguous ? "(?![\\p{L}\\p{N}+#&'-]|\\.\\p{L})" : "(?![\\p{L}\\p{N}+#]|\\.\\p{L})";
		return Pattern.compile("(?<![\\p{L}\\p{N}+#.&-])" + Pattern.quote(name) + boundaryAfter,
				ambiguous ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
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
