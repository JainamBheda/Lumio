package com.lumio.resume.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.lumio.resume.domain.ResumeExtractionSchema.Achievement;
import com.lumio.resume.domain.ResumeExtractionSchema.Certification;
import com.lumio.resume.domain.ResumeExtractionSchema.Education;
import com.lumio.resume.domain.ResumeExtractionSchema.Experience;
import com.lumio.resume.domain.ResumeExtractionSchema.ExtractionMethod;
import com.lumio.resume.domain.ResumeExtractionSchema.FieldValue;
import com.lumio.resume.domain.ResumeExtractionSchema.Identity;
import com.lumio.resume.domain.ResumeExtractionSchema.Project;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeData;
import com.lumio.resume.domain.ResumeExtractionSchema.SourceSection;
import com.lumio.resume.domain.ResumeExtractionSchema.ValidationStatus;

/** Conservative pattern-based parsing. Every value keeps a verbatim line as evidence. */
@Service
public class DeterministicResumeParser {
	private static final Pattern EMAIL = Pattern.compile("(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}");
	private static final Pattern PHONE = Pattern.compile("(?<!\\w)(?:\\+?\\d[\\d(). -]{7,}\\d)(?!\\w)");
	private static final Pattern URL = Pattern.compile("(?i)(?:https?://|www\\.)[^\\s<>]+|(?:linkedin\\.com|github\\.com)/[^\\s<>]+");
	private static final Pattern DATES = Pattern.compile("(?i)(\\b(?:19|20)\\d{2}(?:[-/](?:0?[1-9]|1[0-2]))?\\b|\\b(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\s+(?:19|20)\\d{2}\\b|\\bpresent\\b|\\bcurrent\\b)");
	private static final Pattern GRADE = Pattern.compile("(?i)(?:CGPA|GPA|percentage|percent|score)\\s*[:=\\-]?\\s*((?:\\d{1,2}\\.\\d{1,2}\\s*/\\s*10)|(?:\\d{1,2}(?:\\.\\d+)?\\s*%?))");
	private static final Pattern DEGREE = Pattern.compile("(?i)\\b(B\\.?Tech|B\\.?E\\.?|B\\.?Sc\\.?|M\\.?Tech|M\\.?E\\.?|M\\.?Sc\\.?|M\\.?B\\.?A\\.?|Ph\\.?D\\.?|Bachelor(?: of [A-Za-z ]+)?|Master(?: of [A-Za-z ]+)?|Diploma(?: in [A-Za-z ]+)?)\\b");
	private static final Pattern AT_JOB = Pattern.compile("^\\s*(.{2,90}?)\\s+at\\s+(.{2,100}?)(?:\\s*[|,–—-]\\s*(.*))?\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern BULLET = Pattern.compile("^\\s*(?:[•●▪◦*–—-]|\\d+[.)])\\s*(.+)$");
	private static final Pattern SECTION = Pattern.compile("(?i)^(?:about(?: me)?|summary|profile|objective|contact|education|academic(?: background| qualifications)?|experience|work experience|professional experience|employment(?: history)?|projects?|personal projects|technical skills|skills|core competencies|technical competencies|programming languages|frameworks|technologies|developer tools|tools|platforms|certifications?|licenses?|achievements?|awards?|accomplishments?|publications?|leadership)\\s*:?$");
	private static final Map<String, String> SKILL_DICTIONARY = skillDictionary();

	public ResumeData parse(String source) {
		String normalized = new ResumeTextNormalizer().normalize(source);
		if (normalized.isBlank()) return empty();
		List<String> lines = normalized.lines().map(String::strip).filter(line -> !line.isBlank()).toList();
		Map<SourceSection, List<String>> sections = splitSections(lines);
		return new ResumeData(parseIdentity(lines), parseEducation(sections.get(SourceSection.EDUCATION)),
				parseExperience(sections.get(SourceSection.EXPERIENCE)), parseProjects(sections.get(SourceSection.PROJECTS)),
				parseSkills(lines, sections), parseCertifications(sections.get(SourceSection.CERTIFICATIONS)),
				parseAchievements(sections.get(SourceSection.ACHIEVEMENTS)));
	}

	private static Map<SourceSection, List<String>> splitSections(List<String> lines) {
		Map<SourceSection, List<String>> result = new LinkedHashMap<>();
		SourceSection current = SourceSection.HEADER;
		for (String line : lines) {
			if (SECTION.matcher(line).matches()) {
				current = sectionFor(line);
				continue;
			}
			result.computeIfAbsent(current, ignored -> new ArrayList<>()).add(line);
		}
		return result;
	}

	private static SourceSection sectionFor(String heading) {
		String key = heading.toLowerCase(Locale.ROOT);
		if (key.contains("education") || key.contains("academic")) return SourceSection.EDUCATION;
		if (key.contains("experience") || key.contains("employment")) return SourceSection.EXPERIENCE;
		if (key.contains("project")) return SourceSection.PROJECTS;
		if (key.contains("skill") || key.contains("competenc") || key.contains("programming")
				|| key.contains("framework") || key.contains("technolog") || key.contains("tool") || key.contains("platform")) return SourceSection.SKILLS;
		if (key.contains("certification") || key.contains("license")) return SourceSection.CERTIFICATIONS;
		if (key.contains("achievement") || key.contains("award") || key.contains("accomplishment")
				|| key.contains("publication") || key.contains("leadership")) return SourceSection.ACHIEVEMENTS;
		return SourceSection.HEADER;
	}

	private static Identity parseIdentity(List<String> lines) {
		FieldValue name = null, email = null, phone = null, location = null, linkedIn = null, gitHub = null, portfolio = null;
		List<FieldValue> otherLinks = new ArrayList<>();
		for (String line : lines) {
			Matcher emailMatch = EMAIL.matcher(line);
			if (email == null && emailMatch.find()) email = field(emailMatch.group(), line, SourceSection.IDENTITY, .99, ValidationStatus.VALID);
			Matcher phoneMatch = PHONE.matcher(line);
			if (phone == null && phoneMatch.find() && phoneMatch.group().replaceAll("\\D", "").length() >= 10) {
				phone = field(phoneMatch.group().strip(), line, SourceSection.IDENTITY, .88, ValidationStatus.NEEDS_REVIEW);
			}
			Matcher urlMatch = URL.matcher(line);
			while (urlMatch.find()) {
				String url = normalizeUrl(urlMatch.group());
				FieldValue value = field(urlMatch.group(), line, SourceSection.IDENTITY, .97, validUrl(url) ? ValidationStatus.VALID : ValidationStatus.NEEDS_REVIEW);
				String lower = url.toLowerCase(Locale.ROOT);
				if (linkedIn == null && lower.contains("linkedin.com")) linkedIn = value;
				else if (gitHub == null && lower.contains("github.com")) gitHub = value;
				else if (portfolio == null) portfolio = value;
				else otherLinks.add(value);
			}
			Matcher labeled = Pattern.compile("(?i)^\\s*(name|location)\\s*:\\s*(.{2,160})$").matcher(line);
			if (labeled.matches()) {
				if (labeled.group(1).equalsIgnoreCase("name") && name == null)
					name = field(labeled.group(2).strip(), line, SourceSection.IDENTITY, .96, ValidationStatus.VALID);
				if (labeled.group(1).equalsIgnoreCase("location") && location == null)
					location = field(labeled.group(2).strip(), line, SourceSection.IDENTITY, .95, ValidationStatus.VALID);
			}
		}
		if (name == null && !lines.isEmpty()) {
			String first = lines.get(0);
			if (first.matches("[\\p{L}][\\p{L} .'-]{1,79}") && first.trim().split("\\s+").length <= 6)
				name = field(first, first, SourceSection.HEADER, .55, ValidationStatus.NEEDS_REVIEW);
		}
		return new Identity(name, email, phone, location, linkedIn, gitHub, portfolio, List.copyOf(otherLinks));
	}

	private static List<Education> parseEducation(List<String> lines) {
		List<Education> values = new ArrayList<>();
		if (lines == null) return values;
		for (String line : lines) {
			Matcher degree = DEGREE.matcher(line);
			Matcher date = DATES.matcher(line);
			Matcher grade = GRADE.matcher(line);
			FieldValue degreeValue = degree.find() ? field(degree.group(), line, SourceSection.EDUCATION, .82, ValidationStatus.NEEDS_REVIEW) : null;
			FieldValue institution = findTerm(line, "(?i)([\\p{L}0-9&.,'() -]{2,100}(?:university|college|institute|school|academy))", SourceSection.EDUCATION, .84);
			FieldValue start = null, end = null;
			if (date.find()) {
				String first = normalizeDate(date.group());
				start = field(first, line, SourceSection.EDUCATION, .68, ValidationStatus.NEEDS_REVIEW);
				if (date.find()) end = field(normalizeDate(date.group()), line, SourceSection.EDUCATION, .68, ValidationStatus.NEEDS_REVIEW);
			}
			FieldValue gradeValue = grade.find() ? field(grade.group(1).strip(), line, SourceSection.EDUCATION, .92, ValidationStatus.VALID) : null;
			if (degreeValue != null || institution != null || gradeValue != null || start != null)
				values.add(new Education(institution, degreeValue, null, start, end, gradeValue, List.of()));
		}
		return values;
	}

	private static List<Experience> parseExperience(List<String> lines) {
		List<Experience> values = new ArrayList<>();
		if (lines == null) return values;
		Experience current = null;
		for (String line : lines) {
			Matcher anchor = AT_JOB.matcher(line);
			if (anchor.matches()) {
				FieldValue title = field(anchor.group(1).strip(), line, SourceSection.EXPERIENCE, .82, ValidationStatus.NEEDS_REVIEW);
				FieldValue company = field(anchor.group(2).strip(), line, SourceSection.EXPERIENCE, .82, ValidationStatus.NEEDS_REVIEW);
				String details = anchor.group(3) == null ? "" : anchor.group(3).strip();
				List<String> dateValues = dates(line);
				List<FieldValue> responsibilities = details.isBlank() || details.matches("(?i)(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+(?:19|20)\\d{2}.*|(?:19|20)\\d{2}.*|present|current")
						? new ArrayList<>() : new ArrayList<>(List.of(field(details, line, SourceSection.EXPERIENCE, .75, ValidationStatus.NEEDS_REVIEW)));
				current = new Experience(company, title, null, null,
						dateValues.isEmpty() ? null : field(dateValues.get(0), line, SourceSection.EXPERIENCE, .72, ValidationStatus.NEEDS_REVIEW),
						dateValues.size() < 2 ? null : field(dateValues.get(1), line, SourceSection.EXPERIENCE, .72, ValidationStatus.NEEDS_REVIEW), responsibilities,
						technologies(line, SourceSection.EXPERIENCE), new ArrayList<>(quantified(line)));
				values.add(current);
				continue;
			}
			Matcher bullet = BULLET.matcher(line);
			if (current != null && bullet.matches()) {
				String content = bullet.group(1).strip();
				current.responsibilities().add(field(content, line, SourceSection.EXPERIENCE, .80, ValidationStatus.NEEDS_REVIEW));
				current.technologies().addAll(technologies(line, SourceSection.EXPERIENCE));
				current.accomplishments().addAll(quantified(line));
			}
		}
		return values;
	}

	private static List<Project> parseProjects(List<String> lines) {
		List<Project> values = new ArrayList<>();
		if (lines == null) return values;
		Project current = null;
		for (String line : lines) {
			Matcher bullet = BULLET.matcher(line);
			if (line.matches("(?i)^\\s*(?:project\\s*:?\\s*)?[^•●▪◦*]{3,100}(?:\\s+[|–—-].*)?$") && !bullet.matches()
					&& !line.matches("(?i)^.*(?:http|github|technolog|built|developed|implemented).*$")) {
				FieldValue name = field(line.replaceFirst("(?i)^project\\s*:?\\s*", "").strip(), line,
						SourceSection.PROJECTS, .62, ValidationStatus.NEEDS_REVIEW);
				current = new Project(name, null, null, technologies(line, SourceSection.PROJECTS),
						urlField(line, "github.com", SourceSection.PROJECTS), urlField(line, "http", SourceSection.PROJECTS), new ArrayList<>());
				values.add(current);
			} else if (current != null) {
				String content = bullet.matches() ? bullet.group(1).strip() : line;
				current.contributions().add(field(content, line, SourceSection.PROJECTS, .72, ValidationStatus.NEEDS_REVIEW));
				current.technologies().addAll(technologies(line, SourceSection.PROJECTS));
			}
		}
		return values;
	}

	private static List<FieldValue> parseSkills(List<String> lines, Map<SourceSection, List<String>> sections) {
		Set<String> found = new LinkedHashSet<>();
		List<FieldValue> skills = new ArrayList<>();
		for (var entry : sections.entrySet()) {
			for (String line : entry.getValue()) {
			for (FieldValue value : technologies(line, entry.getKey())) {
				String key = value.normalizedValue().toLowerCase(Locale.ROOT);
				if (found.add(key)) skills.add(value);
			}
			}
		}
		return skills;
	}

	private static List<FieldValue> technologies(String line, SourceSection section) {
		List<FieldValue> result = new ArrayList<>();
		String lower = line.toLowerCase(Locale.ROOT);
		SKILL_DICTIONARY.forEach((key, label) -> {
			if (Pattern.compile("(?i)(?<![\\p{Alnum}+#.])" + Pattern.quote(key) + "(?![\\p{Alnum}+#.])").matcher(lower).find())
				result.add(field(label, line, section, section == SourceSection.SKILLS ? .90 : .62,
						section == SourceSection.SKILLS ? ValidationStatus.VALID : ValidationStatus.NEEDS_REVIEW));
		});
		return result;
	}

	private static List<Certification> parseCertifications(List<String> lines) {
		List<Certification> result = new ArrayList<>();
		if (lines == null) return result;
		for (String line : lines) {
			if (line.isBlank()) continue;
			FieldValue name = field(line.replaceFirst("^[•●▪◦*–—-]\\s*", "").strip(), line,
					SourceSection.CERTIFICATIONS, .65, ValidationStatus.NEEDS_REVIEW);
			result.add(new Certification(name, null, dateField(line, 0, SourceSection.CERTIFICATIONS),
					dates(line).size() > 1 ? dateField(line, 1, SourceSection.CERTIFICATIONS) : null,
					findTerm(line, "(?i)(?:credential|id)\\s*[:#]?\\s*([A-Z0-9-]{4,40})", SourceSection.CERTIFICATIONS, .75),
					urlField(line, "http", SourceSection.CERTIFICATIONS)));
		}
		return result;
	}

	private static List<Achievement> parseAchievements(List<String> lines) {
		List<Achievement> result = new ArrayList<>();
		if (lines == null) return result;
		for (String line : lines) if (!line.isBlank())
			result.add(new Achievement(field(line.replaceFirst("^[•●▪◦*–—-]\\s*", "").strip(), line,
					SourceSection.ACHIEVEMENTS, .66, ValidationStatus.NEEDS_REVIEW), null, null,
					dateField(line, 0, SourceSection.ACHIEVEMENTS), urlField(line, "http", SourceSection.ACHIEVEMENTS)));
		return result;
	}

	private static FieldValue dateField(String line, int index, SourceSection section) {
		List<String> values = dates(line);
		return values.size() > index ? field(values.get(index), line, section, .72, ValidationStatus.NEEDS_REVIEW) : null;
	}
	private static List<String> dates(String line) {
		List<String> values = new ArrayList<>();
		Matcher matcher = DATES.matcher(line);
		while (matcher.find()) values.add(normalizeDate(matcher.group()));
		return values;
	}
	private static String normalizeDate(String value) {
		String cleaned = value.strip();
		if (cleaned.matches("(?i)present|current")) return "Present";
		Matcher monthYear = Pattern.compile("(?i)^([a-z]+)\\s+((?:19|20)\\d{2})$").matcher(cleaned);
		if (monthYear.matches()) return monthYear.group(1).substring(0, 1).toUpperCase(Locale.ROOT)
				+ monthYear.group(1).substring(1).toLowerCase(Locale.ROOT) + " " + monthYear.group(2);
		return cleaned.replace('/', '-');
	}
	private static FieldValue findTerm(String line, String regex, SourceSection section, double confidence) {
		Matcher matcher = Pattern.compile(regex).matcher(line);
		return matcher.find() ? field(matcher.group(1).strip(), line, section, confidence, ValidationStatus.NEEDS_REVIEW) : null;
	}
	private static FieldValue urlField(String line, String contains, SourceSection section) {
		Matcher matcher = URL.matcher(line);
		while (matcher.find()) if (matcher.group().toLowerCase(Locale.ROOT).contains(contains)) {
			String value = normalizeUrl(matcher.group());
			return field(value, line, section, .95, validUrl(value) ? ValidationStatus.VALID : ValidationStatus.NEEDS_REVIEW);
		}
		return null;
	}
	private static String normalizeUrl(String value) {
		String cleaned = value.replaceAll("[),.;]+$", "");
		return cleaned.startsWith("www.") ? "https://" + cleaned : cleaned.startsWith("http") ? cleaned : "https://" + cleaned;
	}
	private static boolean validUrl(String value) { return value.matches("(?i)^https?://[^\\s]+$"); }
	private static List<FieldValue> quantified(String line) {
		return line.matches(".*\\d+(?:%|x|\\+)?(?:\\s+\\w+).*" )
				? List.of(field(line, line, SourceSection.EXPERIENCE, .66, ValidationStatus.NEEDS_REVIEW)) : List.of();
	}
	private static FieldValue field(String value, String evidence, SourceSection section, double confidence, ValidationStatus validation) {
		if (value == null || value.isBlank() || evidence == null || evidence.isBlank()) return null;
		return new FieldValue(value.strip(), value.strip(), null, evidence.strip(), section, evidence.strip(),
				ExtractionMethod.DETERMINISTIC, confidence, validation);
	}
	private static ResumeData empty() {
		return new ResumeData(new Identity(null, null, null, null, null, null, null, List.of()),
				List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
	}
	private static Map<String, String> skillDictionary() {
		String[] terms = {"Java", "Python", "C", "C++", "C#", "JavaScript", "TypeScript", "Go", "Rust", "Kotlin", "Swift", "PHP", "Ruby", "SQL", "HTML", "CSS", "React", "Next.js", "Angular", "Vue", "Node.js", "Spring Boot", "Spring", "Django", "Flask", "FastAPI", ".NET", "Express", "PostgreSQL", "MySQL", "MongoDB", "Redis", "Oracle", "SQLite", "Docker", "Kubernetes", "AWS", "Azure", "GCP", "Google Cloud", "Terraform", "Jenkins", "Git", "GitHub", "Linux", "Kafka", "RabbitMQ", "GraphQL", "REST", "Machine Learning", "TensorFlow", "PyTorch", "Pandas", "NumPy", "Power BI", "Tableau", "Figma", "Excel"};
		Map<String, String> map = new LinkedHashMap<>();
		for (String term : terms) map.put(term.toLowerCase(Locale.ROOT), term);
		return Collections.unmodifiableMap(map);
	}
}
