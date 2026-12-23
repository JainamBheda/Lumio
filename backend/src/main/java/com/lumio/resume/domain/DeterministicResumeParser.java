package com.lumio.resume.domain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

/**
 * Conservative pattern-based parsing. Every value keeps a verbatim line as evidence;
 * a value that wraps over several lines cites the first of them.
 */
@Service
public class DeterministicResumeParser {
	private static final Pattern EMAIL = Pattern.compile("(?i)[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}");
	private static final Pattern PHONE = Pattern.compile("(?<!\\w)(?:\\+?\\d[\\d(). -]{7,}\\d)(?!\\w)");
	private static final Pattern URL = Pattern.compile("(?i)(?<![@\\w./-])(?:(?:https?://|www\\.)[^\\s<>|,]+"
			+ "|(?:[a-z0-9-]+\\.)*(?:linkedin\\.com|github\\.com|gitlab\\.com|leetcode\\.com|hackerrank\\.com|codechef\\.com|codeforces\\.com|github\\.io|vercel\\.app|netlify\\.app)(?![a-z0-9.-])(?:/[^\\s<>|,]*)?)");

	private static final String MONTH = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)";
	private static final String DATE_TOKEN = "(?:\\b" + MONTH + "\\b\\.?\\s*,?\\s*(?:19|20)\\d{2}\\b|\\b(?:0?[1-9]|1[0-2])/(?:19|20)\\d{2}\\b"
			+ "|\\b(?:19|20)\\d{2}[-/](?:0[1-9]|1[0-2])\\b|\\b(?:19|20)\\d{2}\\b|\\bpresent\\b|\\bcurrent\\b|\\bongoing\\b)";
	private static final Pattern DATES = Pattern.compile("(?i)" + DATE_TOKEN);
	private static final Pattern DATE_RANGE = Pattern.compile("(?i)\\(?" + DATE_TOKEN + "(?:\\s*(?:-|–|—|\\bto\\b)\\s*" + DATE_TOKEN + ")?\\)?");

	private static final Pattern DEGREE = Pattern.compile("(?i)(?<![\\p{L}])(?:B\\.?\\s?Tech\\.?|M\\.?\\s?Tech\\.?|B\\.E\\.?|M\\.E\\.?|(?-i:BE|ME)(?=\\s)"
			+ "|B\\.?Sc\\.?|M\\.?Sc\\.?|M\\.?B\\.?A\\.?|BCA|MCA|BBA|B\\.?Com\\.?|M\\.?Com\\.?|Ph\\.?D\\.?"
			+ "|(?:Bachelor|Master)(?:['’]s)?(?: of (?:Computer Applications|Business Administration|Management Studies|[A-Za-z]+))?"
			+ "|Diploma|Higher Secondary(?: School| Certificate| Education)?|Senior Secondary|Secondary School(?: Certificate| Education)?"
			+ "|HSC|SSC|Class (?:XII|X|12|10)(?:th)?|12th|10th|Intermediate)(?![\\p{L}])(?:\\s*\\([^)]{1,30}\\))?");
	private static final Pattern INSTITUTION = Pattern.compile("(?i)\\b(?:university|college|institute|school|academy|vidyalaya|vidyapeeth|polytechnic|IIT|NIT|IIIT|BITS)\\b");
	private static final Pattern GRADE_LABELLED = Pattern.compile("(?i)\\b(?:CGPA|SGPA|CPI|GPA|percentage|percent|aggregate|score|marks)\\s*[:=\\-]?\\s*(\\d{1,3}(?:\\.\\d+)?(?:\\s*/\\s*\\d{1,3}(?:\\.\\d+)?)?\\s*%?)");
	private static final Pattern GRADE_TRAILING = Pattern.compile("(?i)(\\d{1,2}(?:\\.\\d{1,2})?(?:\\s*/\\s*10)?\\s*(?:CGPA|SGPA|CPI|GPA)\\b|\\d{2,3}(?:\\.\\d+)?\\s*%)");
	private static final Pattern EDUCATION_LABEL = Pattern.compile("(?i)^(honou?rs|minor|coursework|relevant coursework|specialization|specialisation|major|branch|stream)\\s*(?:in\\b|:)\\s*(.+)$");

	private static final Pattern BULLET = Pattern.compile("^\\s*(?:[•●▪◦‣∙○■➢➤*–—\\-\\uf0b7]\\s*|\\d{1,2}[.)]\\s+)(.+)$");
	/** How a sentence about work begins, for documents that draw their bullets as shapes. */
	private static final Pattern ACTION_START = Pattern.compile("^(?:\\p{Lu}\\p{Ll}+ed|Built|Led|Wrote|Made|Ran|Drove|Won|Cut)\\b.*");
	private static final Pattern COMPANY_SUFFIX = Pattern.compile("(?i).*\\b(?:inc|ltd|llp|llc|co|corp|pvt)\\.$");
	private static final Pattern ROLE_WORD = Pattern.compile("(?i)\\b(?:engineer|developer|intern(?:ship)?|analyst|manager|consultant|designer|lead|associate|trainee|architect|scientist|specialist|officer|assistant|executive|administrator|tester|head|director|founder|member|coordinator|researcher|programmer|freelancer|volunteer|mentor|teacher)\\b");
	private static final Pattern PLACE = Pattern.compile("(?i)^(?:remote|hybrid|on-?site|(?:[\\p{L} .]+,\\s*)?(?:india|mumbai|navi mumbai|thane|pune|bengaluru|bangalore|hyderabad|chennai|delhi|new delhi|gurugram|gurgaon|noida|kolkata|ahmedabad|jaipur|indore|surat))$");
	private static final Pattern LINK_LABEL = Pattern.compile("(?i)^(?:git ?hub|gitlab|live(?: demo)?|demo|link|website|code|source(?: code)?|repository|repo)$");
	private static final Pattern SECTION = Pattern.compile("(?i)^(?:about(?: me)?|(?:professional )?summary|profile|(?:career )?objective|contact|education(?:al qualifications?)?|academic(?:s| background| qualifications| details)?"
			+ "|experience|work experience|professional experience|employment(?: history)?|work history|internships?|internship experience"
			+ "|projects?|personal projects|academic projects|key projects|technical skills|skills(?: ?& ?(?:tools|interests))?|key skills|core competencies|technical competencies|programming languages|frameworks|technologies|developer tools|tools|platforms"
			+ "|certifications?|certificates|licenses?|courses|achievements?|awards?|accomplishments?|certifications? ?& ?achievements|achievements ?& ?certifications|publications?|leadership|positions? of responsibility|extra[ -]?curriculars?(?: activities)?|co-?curricular activities"
			+ "|interests|hobbies|languages(?: known)?|declaration|references)\\s*:?$");
	private static final String[] KNOWN_SKILLS = {"Java", "Python", "C", "C++", "C#", "JavaScript", "TypeScript", "Go", "Rust", "Kotlin", "Swift", "PHP", "Ruby", "SQL", "HTML", "CSS", "React", "Next.js", "Angular", "Vue", "Node.js", "Spring Boot", "Spring", "Django", "Flask", "FastAPI", ".NET", "Express", "PostgreSQL", "MySQL", "MongoDB", "Redis", "Oracle", "SQLite", "Docker", "Kubernetes", "AWS", "Azure", "GCP", "Google Cloud", "Terraform", "Jenkins", "Git", "GitHub", "Linux", "Kafka", "RabbitMQ", "GraphQL", "REST", "Machine Learning", "TensorFlow", "PyTorch", "Pandas", "NumPy", "Power BI", "Tableau", "Figma", "Excel"};

	private static final Pattern SUMMARY_HEADING = Pattern.compile("(?i)^(?:about(?: me)?|(?:professional )?summary|profile|(?:career )?objective)\\s*:?$");

	public ResumeData parse(String source) {
		String normalized = new ResumeTextNormalizer().normalize(source);
		if (normalized.isBlank()) return empty();
		List<String> lines = normalized.lines().map(String::strip).filter(line -> !line.isBlank()).toList();
		Map<SourceSection, List<String>> sections = splitSections(lines);
		return new ResumeData(parseIdentity(lines, sections.getOrDefault(SourceSection.HEADER, List.of())),
				parseEducation(sections.getOrDefault(SourceSection.EDUCATION, List.of())),
				parseExperience(sections.getOrDefault(SourceSection.EXPERIENCE, List.of())),
				parseProjects(sections.getOrDefault(SourceSection.PROJECTS, List.of())),
				parseSkills(sections),
				parseCertifications(sections.getOrDefault(SourceSection.CERTIFICATIONS, List.of())),
				parseAchievements(sections.getOrDefault(SourceSection.ACHIEVEMENTS, List.of())));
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
		if (key.startsWith("education") || key.startsWith("academic") && !key.contains("project")) return SourceSection.EDUCATION;
		if (key.contains("project")) return SourceSection.PROJECTS;
		if (key.contains("experience") || key.contains("employment") || key.contains("work history")
				|| key.startsWith("internship")) return SourceSection.EXPERIENCE;
		if (key.contains("certific") || key.contains("license") || key.contains("courses")) return SourceSection.CERTIFICATIONS;
		if (key.contains("achievement") || key.contains("award") || key.contains("accomplishment") || key.contains("publication")
				|| key.contains("leadership") || key.contains("responsibility") || key.contains("curricular")) return SourceSection.ACHIEVEMENTS;
		if (key.contains("skill") || key.contains("competenc") || key.contains("programming")
				|| key.contains("framework") || key.contains("technolog") || key.contains("tool") || key.contains("platform")) return SourceSection.SKILLS;
		if (key.startsWith("interest") || key.startsWith("hobbies") || key.startsWith("languages")
				|| key.startsWith("declaration") || key.startsWith("references")) return SourceSection.UNKNOWN;
		return SourceSection.HEADER;
	}

	// ---- identity ----

	private static Identity parseIdentity(List<String> lines, List<String> header) {
		FieldValue name = null, email = null, phone = null, location = null, linkedIn = null, gitHub = null, portfolio = null;
		List<FieldValue> otherLinks = new ArrayList<>();
		for (String line : lines) {
			Matcher emailMatch = EMAIL.matcher(line);
			if (email == null && emailMatch.find()) email = field(emailMatch.group(), line, SourceSection.IDENTITY, .99, ValidationStatus.VALID);
			// Digits in an address, such as asha9876543210@example.com, are not a phone number.
			Matcher phoneMatch = PHONE.matcher(EMAIL.matcher(visible(line)).replaceAll(" | "));
			if (phone == null && phoneMatch.find() && phoneMatch.group().replaceAll("\\D", "").length() >= 10) {
				phone = field(phoneMatch.group().strip(), line, SourceSection.IDENTITY, .88, ValidationStatus.NEEDS_REVIEW);
			}
			Matcher labeled = Pattern.compile("(?i)^\\s*(name|location|address)\\s*:\\s*(.{2,160})$").matcher(line);
			if (labeled.matches()) {
				if (labeled.group(1).equalsIgnoreCase("name")) {
					if (name == null) name = field(labeled.group(2).strip(), line, SourceSection.IDENTITY, .96, ValidationStatus.VALID);
				} else if (location == null) {
					location = field(labeled.group(2).strip(), line, SourceSection.IDENTITY, .95, ValidationStatus.VALID);
				}
			}
		}
		// Links in the header belong to the person; links further down belong to a project.
		for (String line : header) {
			Matcher urlMatch = URL.matcher(line);
			while (urlMatch.find()) {
				String url = normalizeUrl(urlMatch.group());
				FieldValue value = field(url, line, SourceSection.IDENTITY, .97, ValidationStatus.VALID);
				String lower = url.toLowerCase(Locale.ROOT);
				if (linkedIn == null && lower.contains("linkedin.com")) linkedIn = value;
				else if (gitHub == null && lower.contains("github.com")) gitHub = value;
				else if (portfolio == null && !lower.matches(".*(?:leetcode|hackerrank|codechef|codeforces|gitlab)\\.com.*")) portfolio = value;
				else otherLinks.add(value);
			}
		}
		for (String line : header.subList(0, Math.min(8, header.size()))) {
			if (location != null) break;
			for (String part : visible(line).split("\\s*[|•·]\\s*")) {
				if (PLACE.matcher(part).matches() || part.matches("\\p{Lu}[\\p{L} .'-]{1,40},\\s*\\p{Lu}[\\p{L} .'-]{1,40}")) {
					location = field(part, line, SourceSection.IDENTITY, .80, ValidationStatus.NEEDS_REVIEW);
					break;
				}
			}
		}
		if (name == null && !lines.isEmpty()) {
			String first = visible(lines.get(0));
			if (first.matches("[\\p{L}][\\p{L} .'-]{1,79}") && first.trim().split("\\s+").length <= 6)
				name = field(first, lines.get(0), SourceSection.HEADER, .55, ValidationStatus.NEEDS_REVIEW);
		}
		return new Identity(name, email, phone, location, linkedIn, gitHub, portfolio, List.copyOf(otherLinks),
				headline(lines, name), summary(lines));
	}

	/** The job title printed right under the name, such as "Software Engineer". */
	private static FieldValue headline(List<String> lines, FieldValue name) {
		if (name == null || lines.size() < 2 || !lines.get(0).contains(name.normalizedValue())) return null;
		String line = lines.get(1);
		String shown = visible(line);
		if (shown.length() > 100 || SECTION.matcher(shown).matches() || !ROLE_WORD.matcher(shown).find() || shown.endsWith(".")
				|| shown.matches(".*\\d.*") || EMAIL.matcher(line).find() || URL.matcher(line).find()) return null;
		return field(shown, line, SourceSection.HEADER, .75, ValidationStatus.NEEDS_REVIEW);
	}

	/** The text under a "Summary", "Profile" or "Objective" heading, joined over its lines. */
	private static FieldValue summary(List<String> lines) {
		String first = null;
		StringBuilder text = new StringBuilder();
		boolean inside = false;
		for (String line : lines) {
			if (SECTION.matcher(line).matches()) {
				if (first != null) break;
				inside = SUMMARY_HEADING.matcher(line).matches();
				continue;
			}
			// Contact lines set beside a summary are not part of it.
			if (!inside || EMAIL.matcher(line).find() || URL.matcher(line).find() || PHONE.matcher(line).find()) continue;
			Matcher bullet = BULLET.matcher(line);
			String part = bullet.matches() ? bullet.group(1).strip() : line;
			// Longer than one field can hold: left for the candidate rather than cut in the middle.
			if (text.length() + part.length() > 990) return null;
			if (first == null) first = line;
			else text.append(' ');
			text.append(part);
		}
		return first == null ? null : field(text.toString(), first, SourceSection.HEADER, .85, ValidationStatus.NEEDS_REVIEW);
	}

	// ---- shared block splitting for experience and projects ----

	/** One piece of body text: the joined value and the first source line it came from. */
	private static final class Item {
		private final String evidence;
		private final StringBuilder text;
		private String lastLine;

		private Item(String text, String line) {
			this.evidence = line;
			this.text = new StringBuilder(text);
			this.lastLine = line;
		}

		private void append(String line) {
			if (text.length() + line.length() < 990) text.append(' ').append(line);
			lastLine = line;
		}
	}

	private static final class Block {
		private final List<String> headers = new ArrayList<>();
		private final List<Item> bullets = new ArrayList<>();
		private final List<Item> prose = new ArrayList<>();
	}

	private static List<Block> blocks(List<String> lines) {
		List<Block> result = new ArrayList<>();
		Block block = null;
		Item last = null;
		for (String line : lines) {
			Matcher bullet = BULLET.matcher(line);
			if (bullet.matches()) {
				if (block == null) result.add(block = new Block());
				last = new Item(bullet.group(1).strip(), line);
				block.bullets.add(last);
				continue;
			}
			if (last != null && continues(last, line)) {
				last.append(line);
				continue;
			}
			String shown = visible(line);
			boolean prose = readsAsSentence(shown);
			boolean openHeader = block != null && block.bullets.isEmpty() && block.prose.isEmpty() && block.headers.size() < 3
					&& !(hasDate(line) && block.headers.stream().anyMatch(DeterministicResumeParser::hasDate))
					&& !shown.contains("|");
			if (block != null && prose) {
				last = new Item(line, line);
				block.prose.add(last);
			} else if (openHeader) {
				block.headers.add(line);
				last = null;
			} else {
				result.add(block = new Block());
				block.headers.add(line);
				last = null;
			}
		}
		return result;
	}

	/** Whether a line without a bullet character is body text rather than the next heading. */
	private static boolean readsAsSentence(String shown) {
		if (shown.contains("|") || hasDateRange(shown)) return false;
		if (shown.length() > 90) return true;
		if (shown.split("\\s+").length < 3) return false;
		return shown.endsWith(".") && !COMPANY_SUFFIX.matcher(shown).matches() || ACTION_START.matcher(shown).matches();
	}

	private static boolean hasDateRange(String shown) {
		return DATE_RANGE.matcher(shown).results().anyMatch(match -> match.group().matches("(?is).*(?:-|–|—|\\bto\\b).*"));
	}

	/** Whether a line is the rest of the sentence above it, as PDF text wraps. */
	private static boolean continues(Item previous, String line) {
		String shown = visible(line);
		String before = visible(previous.lastLine);
		if (shown.isEmpty() || shown.contains("|") || hasDateRange(shown)) return false;
		char first = shown.charAt(0);
		if (Character.isLowerCase(first) || first == '(' || before.endsWith(",")) return true;
		return before.length() >= 70 && !before.matches(".*[.!?:]$");
	}

	// ---- experience ----

	private static List<Experience> parseExperience(List<String> lines) {
		List<Experience> values = new ArrayList<>();
		for (Block block : blocks(lines)) {
			if (block.headers.isEmpty()) continue;
			FieldValue company = null, title = null, location = null, start = null, end = null;
			List<String[]> parts = new ArrayList<>();
			boolean sawAt = false;
			for (String header : block.headers) {
				List<String> found = dates(header);
				if (start == null && !found.isEmpty()) {
					start = field(found.get(0), header, SourceSection.EXPERIENCE, .85, ValidationStatus.NEEDS_REVIEW);
					if (found.size() > 1) end = field(found.get(1), header, SourceSection.EXPERIENCE, .85, ValidationStatus.NEEDS_REVIEW);
				}
				String rest = withoutDates(header);
				if (rest.matches("(?i).+\\s+at\\s+.+")) sawAt = true;
				List<String> split = new ArrayList<>(Arrays.asList(rest.split("(?i)\\s*\\|\\s*|\\s+[–—-]\\s+|\\s+at\\s+|\\s*[•·]\\s*")));
				if (split.size() == 1 && rest.contains(", ") && !rest.matches("(?i).*,\\s*(?:inc|ltd|llc|llp|pvt|limited)\\b.*")) {
					split = new ArrayList<>(Arrays.asList(rest.split("\\s*,\\s*", 2)));
				}
				for (String part : split) if (!part.isBlank()) parts.add(new String[] {part.strip(), header});
			}
			List<String[]> unnamed = new ArrayList<>();
			for (String[] part : parts) {
				if (location == null && PLACE.matcher(part[0]).matches()) location = field(part[0], part[1], SourceSection.EXPERIENCE, .75, ValidationStatus.NEEDS_REVIEW);
				else if (title == null && ROLE_WORD.matcher(part[0]).find()) title = field(part[0], part[1], SourceSection.EXPERIENCE, .85, ValidationStatus.NEEDS_REVIEW);
				else unnamed.add(part);
			}
			// "Something at Somewhere" names the role first even without a recognised role word.
			if (title == null && sawAt && unnamed.size() > 1) {
				String[] part = unnamed.remove(0);
				title = field(part[0], part[1], SourceSection.EXPERIENCE, .75, ValidationStatus.NEEDS_REVIEW);
			}
			if (!unnamed.isEmpty()) company = field(unnamed.get(0)[0], unnamed.get(0)[1], SourceSection.EXPERIENCE, .82, ValidationStatus.NEEDS_REVIEW);
			if (title == null && unnamed.size() > 1) title = field(unnamed.get(1)[0], unnamed.get(1)[1], SourceSection.EXPERIENCE, .65, ValidationStatus.NEEDS_REVIEW);
			if (start == null && block.bullets.isEmpty() && title == null) continue;

			List<FieldValue> responsibilities = new ArrayList<>();
			List<FieldValue> technologies = new ArrayList<>();
			List<FieldValue> accomplishments = new ArrayList<>();
			List<Item> body = new ArrayList<>(block.prose);
			body.addAll(block.bullets);
			for (Item item : body) {
				FieldValue value = field(item.text.toString(), item.evidence, SourceSection.EXPERIENCE, .80, ValidationStatus.NEEDS_REVIEW);
				responsibilities.add(value);
				addNew(technologies, technologies(item.text.toString(), item.evidence, SourceSection.EXPERIENCE));
				if (item.text.toString().matches(".*\\d+(?:\\.\\d+)?\\s*(?:%|\\+|x\\b|×).*")) accomplishments.add(value);
			}
			FieldValue type = title != null && title.normalizedValue().matches("(?i).*\\bintern(?:ship)?\\b.*")
					? field("Internship", title.evidenceSnippet(), SourceSection.EXPERIENCE, .85, ValidationStatus.NEEDS_REVIEW) : null;
			values.add(new Experience(company, title, type, location, start, end, responsibilities, technologies, accomplishments));
		}
		return values;
	}

	// ---- projects ----

	private static List<Project> parseProjects(List<String> lines) {
		List<Project> values = new ArrayList<>();
		for (Block block : blocks(lines)) {
			if (block.headers.isEmpty()) continue;
			String header = block.headers.get(0);
			String[] parts = withoutDates(header.replaceFirst("(?i)^project\\s*:\\s*", ""))
					.split("\\s*\\|\\s*|\\s+[–—-]\\s+(?=(?i:git ?hub|live|demo|link)\\b)");
			FieldValue name = field(parts[0], header, SourceSection.PROJECTS, .75, ValidationStatus.NEEDS_REVIEW);
			if (name == null) continue;
			List<FieldValue> technologies = new ArrayList<>();
			for (int i = 1; i < parts.length; i++) {
				if (LINK_LABEL.matcher(parts[i].strip()).matches() || URL.matcher(parts[i]).find()) continue;
				for (String item : splitList(parts[i])) {
					addNew(technologies, List.of(field(item, header, SourceSection.PROJECTS, .80, ValidationStatus.NEEDS_REVIEW)));
				}
			}
			List<String> all = new ArrayList<>(block.headers);
			StringBuilder description = new StringBuilder();
			String descriptionEvidence = null;
			boolean unmarkedBullets = block.bullets.isEmpty() && block.prose.size() > 1;
			for (Item item : unmarkedBullets ? List.<Item>of() : block.prose) {
				if (descriptionEvidence == null) descriptionEvidence = item.evidence;
				if (description.length() + item.text.length() < 990) description.append(description.isEmpty() ? "" : " ").append(item.text);
				addNew(technologies, technologies(item.text.toString(), item.evidence, SourceSection.PROJECTS));
				all.add(item.evidence);
			}
			for (String extra : block.headers.subList(1, block.headers.size())) {
				if (!URL.matcher(extra).find()) addNew(technologies, technologies(extra, extra, SourceSection.PROJECTS));
			}
			List<FieldValue> contributions = new ArrayList<>();
			for (Item item : unmarkedBullets ? block.prose : block.bullets) {
				contributions.add(field(item.text.toString(), item.evidence, SourceSection.PROJECTS, .80, ValidationStatus.NEEDS_REVIEW));
				addNew(technologies, technologies(item.text.toString(), item.evidence, SourceSection.PROJECTS));
				all.add(item.evidence);
			}
			FieldValue gitHub = null, demo = null;
			for (String line : all) {
				if (gitHub == null) gitHub = urlField(line, "github.com", SourceSection.PROJECTS);
				FieldValue link = urlField(line, "http", SourceSection.PROJECTS);
				if (demo == null && link != null && !link.normalizedValue().contains("github.com")) demo = link;
			}
			values.add(new Project(name, field(description.toString(), descriptionEvidence, SourceSection.PROJECTS, .70, ValidationStatus.NEEDS_REVIEW),
					null, technologies, gitHub, demo, contributions));
		}
		return values;
	}

	// ---- education ----

	private static final class School {
		private FieldValue institution, degree, specialization, start, end, grade;
		private final List<FieldValue> achievements = new ArrayList<>();

		private boolean isEmpty() {
			return institution == null && degree == null && start == null && end == null && grade == null;
		}

		private Education build() {
			return new Education(institution, degree, specialization, start, end, grade, achievements);
		}
	}

	private static List<Education> parseEducation(List<String> lines) {
		List<Education> values = new ArrayList<>();
		School current = new School();
		for (String raw : lines) {
			Matcher bullet = BULLET.matcher(raw);
			String line = bullet.matches() ? bullet.group(1) : raw;
			List<String> found = dates(line);
			List<String> segments = Arrays.stream(withoutDates(line).split("\\s*[|;]\\s*|\\s*,\\s*(?![^()]*\\))|\\s+[–—-]\\s+"))
					.map(String::strip).filter(segment -> !segment.isBlank()).toList();
			boolean hasDegree = segments.stream().anyMatch(segment -> DEGREE.matcher(segment).find());
			boolean hasInstitution = segments.stream().anyMatch(segment -> !DEGREE.matcher(segment).find() && INSTITUTION.matcher(segment).find());
			if ((hasDegree && current.degree != null) || (hasInstitution && current.institution != null)) {
				values.add(current.build());
				current = new School();
			}
			boolean degreeOnThisLine = false;
			for (String segment : segments) {
				Matcher trailing = GRADE_TRAILING.matcher(segment);
				Matcher labelled = GRADE_LABELLED.matcher(segment);
				Matcher degree = DEGREE.matcher(segment);
				Matcher label = EDUCATION_LABEL.matcher(segment);
				if (labelled.find()) {
					if (current.grade == null) current.grade = education(labelled.group(1).strip(), raw, .92);
				} else if (trailing.find()) {
					if (current.grade == null) current.grade = education(trailing.group(1).strip(), raw, .92);
				} else if (label.matches()) {
					if (label.group(1).toLowerCase(Locale.ROOT).matches("speciali[sz]ation|major|branch|stream"))
						current.specialization = education(label.group(2), raw, .90);
					else current.achievements.add(education(segment, raw, .80));
				} else if (current.degree == null && degree.find()) {
					current.degree = education(degree.group().strip(), raw, .88);
					degreeOnThisLine = true;
					String rest = segment.substring(degree.end()).replaceFirst("(?i)^\\s*(?:in\\b|of\\b|:|-)?\\s*", "").strip();
					if (!rest.isBlank() && INSTITUTION.matcher(rest).find()) {
						Matcher at = Pattern.compile("(?i)^(?:(.*?)\\s*\\b(?:from|at)\\s+)?(.+)$").matcher(rest);
						if (at.matches()) {
							if (at.group(1) != null) current.specialization = education(at.group(1), raw, .75);
							current.institution = education(at.group(2), raw, .80);
						}
					} else if (!rest.isBlank() && current.specialization == null) {
						current.specialization = education(rest, raw, .85);
					}
				} else if (INSTITUTION.matcher(segment).find()) {
					if (current.institution == null) current.institution = education(segment, raw, .86);
				} else if (degreeOnThisLine && current.specialization == null && segment.matches("\\p{L}[\\p{L} &/()-]{2,80}")
						&& !PLACE.matcher(segment).matches()) {
					current.specialization = education(segment, raw, .75);
				}
			}
			if (found.size() > 1) {
				current.start = education(found.get(0), raw, .85);
				current.end = education(found.get(1), raw, .85);
			} else if (found.size() == 1 && current.end == null) {
				// A single date on a qualification is when it finished.
				current.end = education(found.get(0), raw, .70);
			}
		}
		if (!current.isEmpty()) values.add(current.build());
		return values;
	}

	private static FieldValue education(String value, String line, double confidence) {
		return field(value, line, SourceSection.EDUCATION, confidence, confidence >= .9 ? ValidationStatus.VALID : ValidationStatus.NEEDS_REVIEW);
	}

	// ---- skills ----

	/** Everything the skills section lists, then known technologies named in the work itself. */
	private static List<FieldValue> parseSkills(Map<SourceSection, List<String>> sections) {
		List<FieldValue> skills = new ArrayList<>();
		for (String line : sections.getOrDefault(SourceSection.SKILLS, List.of())) {
			String content = visible(line).replaceFirst("^\\s*[•●▪◦‣∙○■➢➤*–—\\-\\uf0b7]\\s*", "").replaceFirst("^[\\p{L} &/+-]{2,45}:\\s*", "");
			for (String item : splitList(content)) {
				addNew(skills, List.of(field(item, line, SourceSection.SKILLS, .90, ValidationStatus.VALID)));
			}
		}
		for (SourceSection section : List.of(SourceSection.EXPERIENCE, SourceSection.PROJECTS, SourceSection.CERTIFICATIONS)) {
			for (String line : sections.getOrDefault(section, List.of())) {
				// "| GitHub" on a project is a link, not a skill.
				String text = String.join(" ", Arrays.stream(line.split("\\|")).map(String::strip)
						.filter(part -> !LINK_LABEL.matcher(part).matches()).toList());
				addNew(skills, technologies(text, line, section));
			}
		}
		return skills;
	}

	private static List<String> splitList(String content) {
		return Arrays.stream(content.split("\\s*[,;|•](?![^()]*\\))\\s*"))
				.map(item -> item.replaceAll("(?<![ .])\\.$", "").strip())
				.filter(item -> !item.isBlank() && item.length() <= 60 && item.split("\\s+").length <= 6)
				.toList();
	}

	/** Adds values not already present, so "Spring" is not repeated beside "Spring Boot". */
	private static void addNew(List<FieldValue> target, List<FieldValue> values) {
		for (FieldValue value : values) {
			if (value == null) continue;
			String key = skillKey(value.normalizedValue());
			Pattern word = Pattern.compile("(?<![\\p{Alnum}+#.])" + Pattern.quote(key) + "(?![\\p{Alnum}+#])");
			if (target.stream().noneMatch(existing -> word.matcher(skillKey(existing.normalizedValue())).find())) target.add(value);
		}
	}

	private static String skillKey(String value) {
		return value.toLowerCase(Locale.ROOT).replaceAll("\\.js\\b", "").replaceAll("\\s*\\([^)]*\\)", "").strip();
	}

	private static List<FieldValue> technologies(String text, String evidence, SourceSection section) {
		List<FieldValue> result = new ArrayList<>();
		String shown = visible(text);
		for (String skill : KNOWN_SKILLS) {
			// One-letter and everyday words must match their capitals to count.
			String flags = skill.length() <= 2 || skill.equals("Excel") || skill.equals("Express") || skill.equals("Swift") ? "" : "(?i)";
			if (Pattern.compile(flags + "(?<![\\p{Alnum}+#.&])" + Pattern.quote(skill) + "(?![\\p{Alnum}+#&])").matcher(shown).find())
				result.add(field(skill, evidence, section, .62, ValidationStatus.NEEDS_REVIEW));
		}
		return result;
	}

	// ---- certifications and achievements ----

	private static List<Item> entries(List<String> lines) {
		List<Item> items = new ArrayList<>();
		Item last = null;
		for (String line : lines) {
			Matcher bullet = BULLET.matcher(line);
			if (!bullet.matches() && last != null && continues(last, line)) {
				last.append(line);
				continue;
			}
			items.add(last = new Item(bullet.matches() ? bullet.group(1).strip() : line, line));
		}
		return items;
	}

	private static List<Certification> parseCertifications(List<String> lines) {
		List<Certification> result = new ArrayList<>();
		for (Item item : entries(lines)) {
			String text = item.text.toString();
			String[] parts = withoutDates(text).split("\\s*\\|\\s*|\\s+[–—-]\\s+");
			FieldValue name = field(parts[0], item.evidence, SourceSection.CERTIFICATIONS, .70, ValidationStatus.NEEDS_REVIEW);
			if (name == null) continue;
			FieldValue issuer = parts.length > 1 && !LINK_LABEL.matcher(parts[1].strip()).matches() && !URL.matcher(parts[1]).find()
					? field(parts[1], item.evidence, SourceSection.CERTIFICATIONS, .65, ValidationStatus.NEEDS_REVIEW) : null;
			List<String> found = dates(text);
			result.add(new Certification(name, issuer,
					found.isEmpty() ? null : field(found.get(0), item.evidence, SourceSection.CERTIFICATIONS, .72, ValidationStatus.NEEDS_REVIEW),
					found.size() < 2 ? null : field(found.get(1), item.evidence, SourceSection.CERTIFICATIONS, .72, ValidationStatus.NEEDS_REVIEW),
					findTerm(item.evidence, "(?i)\\bcredential(?: id)?\\s*[:#]?\\s*([A-Z0-9-]{4,40})", SourceSection.CERTIFICATIONS, .75),
					urlField(item.evidence, "http", SourceSection.CERTIFICATIONS)));
		}
		return result;
	}

	private static List<Achievement> parseAchievements(List<String> lines) {
		List<Achievement> result = new ArrayList<>();
		for (Item item : entries(lines)) {
			List<String> found = dates(item.text.toString());
			result.add(new Achievement(field(item.text.toString(), item.evidence, SourceSection.ACHIEVEMENTS, .70, ValidationStatus.NEEDS_REVIEW), null, null,
					found.isEmpty() ? null : field(found.get(0), item.evidence, SourceSection.ACHIEVEMENTS, .72, ValidationStatus.NEEDS_REVIEW),
					urlField(item.evidence, "http", SourceSection.ACHIEVEMENTS)));
		}
		return result;
	}

	// ---- values ----

	/** The line without web addresses, including any a document only linked to. */
	private static String visible(String line) {
		return URL.matcher(line).replaceAll(" ").replaceAll("\\s+", " ").replaceAll("[\\s|]+$", "")
				.replaceAll("\\|(?:\\s*\\|)+", "|").strip();
	}

	private static boolean hasDate(String line) {
		return DATES.matcher(visible(line)).find();
	}

	private static String withoutDates(String line) {
		return DATE_RANGE.matcher(visible(line)).replaceAll(" ").replaceAll("\\s+", " ")
				.replaceAll("^[\\s|,;:–—-]+|[\\s|,;:–—-]+$", "").strip();
	}

	private static List<String> dates(String line) {
		List<String> values = new ArrayList<>();
		Matcher matcher = DATES.matcher(visible(line));
		while (matcher.find()) values.add(normalizeDate(matcher.group()));
		return values;
	}

	private static String normalizeDate(String value) {
		String cleaned = value.strip();
		if (cleaned.matches("(?i)present|current|ongoing")) return "Present";
		Matcher monthYear = Pattern.compile("(?i)^([a-z]+)\\.?\\s*,?\\s*((?:19|20)\\d{2})$").matcher(cleaned);
		if (monthYear.matches()) return monthYear.group(1).substring(0, 1).toUpperCase(Locale.ROOT)
				+ monthYear.group(1).substring(1).toLowerCase(Locale.ROOT) + " " + monthYear.group(2);
		Matcher numeric = Pattern.compile("^(\\d{1,2})/(\\d{4})$").matcher(cleaned);
		if (numeric.matches()) return numeric.group(2) + "-" + String.format("%02d", Integer.parseInt(numeric.group(1)));
		return cleaned.replace('/', '-');
	}

	private static FieldValue findTerm(String line, String regex, SourceSection section, double confidence) {
		Matcher matcher = Pattern.compile(regex).matcher(line);
		return matcher.find() ? field(matcher.group(1).strip(), line, section, confidence, ValidationStatus.NEEDS_REVIEW) : null;
	}

	private static FieldValue urlField(String line, String contains, SourceSection section) {
		Matcher matcher = URL.matcher(line);
		while (matcher.find()) {
			String value = normalizeUrl(matcher.group());
			if (value.toLowerCase(Locale.ROOT).contains(contains)) return field(value, line, section, .95, ValidationStatus.VALID);
		}
		return null;
	}

	/** Review validation accepts only full addresses, so a scheme is added where the resume omits it. */
	private static String normalizeUrl(String value) {
		String cleaned = value.replaceAll("[),.;]+$", "");
		return cleaned.toLowerCase(Locale.ROOT).startsWith("http") ? cleaned : "https://" + cleaned;
	}

	private static FieldValue field(String value, String evidence, SourceSection section, double confidence, ValidationStatus validation) {
		if (value == null || value.isBlank() || evidence == null || evidence.isBlank()) return null;
		String cleaned = value.strip();
		if (cleaned.length() > 1000) cleaned = cleaned.substring(0, 1000);
		return new FieldValue(cleaned, cleaned, null, evidence.strip(), section, evidence.strip(),
				ExtractionMethod.DETERMINISTIC, confidence, validation);
	}

	private static ResumeData empty() {
		return new ResumeData(new Identity(null, null, null, null, null, null, null, List.of(), null, null),
				List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
	}
}
