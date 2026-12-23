package com.lumio.resume.domain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.lumio.common.skills.SkillCatalog;
import com.lumio.resume.domain.ResumeExtractionSchema.AchievementReview;
import com.lumio.resume.domain.ResumeExtractionSchema.CertificationReview;
import com.lumio.resume.domain.ResumeExtractionSchema.EducationReview;
import com.lumio.resume.domain.ResumeExtractionSchema.ExperienceReview;
import com.lumio.resume.domain.ResumeExtractionSchema.ProjectReview;
import com.lumio.resume.domain.ResumeExtractionSchema.ResumeReviewData;
import com.lumio.resume.domain.TailoredCv.Entry;

/**
 * Orders a candidate's confirmed facts for one listing. It only moves things: what the listing asks for comes first in
 * the skills, in each job's points and among the projects. No sentence is written or reworded, nothing is left out, and
 * jobs and education keep their order, because a CV read out of date order looks like it hides something.
 *
 * <p>The wording between facts is as plain as it can be ("Developer at Beta Labs", commas, one fact a line): many
 * employers read a CV with a parser first, and Lumio's own is a fair stand-in for one (see {@code TailoredCvTest}).
 */
public final class CvTailor {

	private static final Pattern YEAR_MONTH = Pattern.compile("(\\d{4})-(0[1-9]|1[0-2])(?:-\\d{2})?");
	private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};

	private CvTailor() {
	}

	/** @param asked the skills the listing asks for, most important first; may be empty */
	public static TailoredCv tailor(ResumeReviewData data, List<String> asked) {
		List<String> wanted = asked.stream().map(CvTailor::clean).filter(Objects::nonNull).map(SkillCatalog::canonical)
				.distinct().toList();
		List<String> changes = new ArrayList<>();

		Map<String, String> skills = new LinkedHashMap<>();
		strings(data.skills()).forEach(skill -> skills.putIfAbsent(key(skill), skill));
		// A technology confirmed under a job or project is the candidate's own fact too; it just wasn't in the list.
		Map<String, String> places = technologies(data);
		List<String> added = new ArrayList<>();
		for (String skill : wanted) {
			if (!skills.containsKey(key(skill)) && places.containsKey(key(skill))) {
				skills.put(key(skill), skill);
				added.add(skill + " (listed under " + places.get(key(skill)) + ")");
			}
		}
		List<String> matched = wanted.stream().filter(skill -> skills.containsKey(key(skill))).map(skill -> skills.get(key(skill))).toList();
		List<String> missing = wanted.stream().filter(skill -> !skills.containsKey(key(skill))).toList();
		List<String> before = List.copyOf(skills.values());
		List<String> ordered = Stream.concat(matched.stream(), before.stream().filter(skill -> !matched.contains(skill))).toList();
		if (!added.isEmpty()) changes.add("Added to your skills from your own entries: " + String.join(", ", added) + ".");
		if (!ordered.equals(before)) changes.add("Skills the listing asks for come first: " + String.join(", ", matched) + ".");

		List<String> movedIn = new ArrayList<>();
		List<Entry> experience = list(data.experience()).map(job -> {
			List<String> points = strings(job.responsibilities(), job.accomplishments());
			List<String> sorted = first(points, wanted);
			if (!sorted.equals(points)) movedIn.add(Objects.requireNonNullElse(clean(job.company()), "one job"));
			return entry(job, sorted);
		}).filter(CvTailor::hasContent).toList();
		List<Entry> projects = list(data.projects()).map(project -> {
			List<String> points = strings(project.contributions());
			List<String> sorted = first(points, wanted);
			if (!sorted.equals(points)) movedIn.add(Objects.requireNonNullElse(clean(project.name()), "one project"));
			return entry(project, sorted);
		}).filter(CvTailor::hasContent).toList();
		if (!movedIn.isEmpty()) {
			changes.add("Points that mention what the listing asks for come first under "
					+ String.join(", ", new LinkedHashSet<>(movedIn)) + ".");
		}
		List<Entry> closest = projects.stream().sorted(Comparator.comparingLong((Entry project) -> -mentions(project, wanted))).toList();
		if (!closest.equals(projects)) changes.add("Your project closest to the role comes first: " + closest.get(0).title() + ".");

		var person = data.identity();
		return new TailoredCv(person == null ? null : clean(person.fullName()), person == null ? null : clean(person.headline()),
				person == null ? List.of() : strings(Arrays.asList(person.email(), person.phone(), person.location(), bare(person.linkedIn()),
						bare(person.gitHub()), bare(person.portfolio())), list(person.otherProfessionalLinks()).map(CvTailor::bare).toList()),
				person == null ? null : clean(person.summary()), ordered, experience, closest, list(data.education()).map(CvTailor::entry).filter(CvTailor::hasContent).toList(),
				list(data.certifications()).map(CvTailor::line).filter(Objects::nonNull).toList(),
				list(data.achievements()).map(CvTailor::line).filter(Objects::nonNull).toList(), matched, missing, List.copyOf(changes));
	}

	/** Technologies named under jobs and projects, with the place each was first named. */
	private static Map<String, String> technologies(ResumeReviewData data) {
		Map<String, String> places = new LinkedHashMap<>();
		list(data.experience()).forEach(job -> strings(job.technologies()).forEach(name ->
				places.putIfAbsent(key(name), Objects.requireNonNullElse(clean(job.company()), "a job"))));
		list(data.projects()).forEach(project -> strings(project.technologies()).forEach(name ->
				places.putIfAbsent(key(name), Objects.requireNonNullElse(clean(project.name()), "a project"))));
		return places;
	}

	private static Entry entry(ExperienceReview job, List<String> points) {
		return new Entry(join(" at ", job.designation(), job.company()), join(", ", job.employmentType(), job.location()),
				dates(job.startDate(), job.endDate()), points, strings(job.technologies()), List.of());
	}

	private static Entry entry(ProjectReview project, List<String> points) {
		List<String> all = new ArrayList<>();
		if (clean(project.description()) != null) all.add(clean(project.description()));
		points.stream().filter(point -> !all.contains(point)).forEach(all::add);
		String role = clean(project.role());
		return new Entry(join(" ", project.name(), role == null ? null : "(" + role + ")"), "", "", List.copyOf(all), strings(project.technologies()),
				strings(Arrays.asList(bare(project.gitHubUrl()), bare(project.demoUrl()))));
	}

	private static Entry entry(EducationReview study) {
		return new Entry(join(", ", study.degree(), study.specialization()), join(", ", study.institution(), study.grade()),
				dates(study.startDate(), study.endDate()), strings(study.achievements()), List.of(), List.of());
	}

	private static String line(CertificationReview item) {
		return blankToNull(join(" | ", item.name(), item.issuingOrganization(), dates(item.issueDate(), item.expiryDate()),
				clean(item.credentialId()) == null ? null : "ID " + clean(item.credentialId()), bare(item.verificationUrl())));
	}

	private static String line(AchievementReview item) {
		return blankToNull(join(" | ", item.title(), item.description(), item.organization(), date(item.date()), bare(item.verificationUrl())));
	}

	private static boolean hasContent(Entry entry) {
		return !entry.title().isEmpty() || !entry.detail().isEmpty() || !entry.bullets().isEmpty();
	}

	/** Points naming a wanted skill, then the rest; each group keeps the candidate's order. */
	private static List<String> first(List<String> points, List<String> wanted) {
		return Stream.concat(points.stream().filter(point -> names(point, wanted)), points.stream().filter(point -> !names(point, wanted)))
				.toList();
	}

	private static boolean names(String text, List<String> wanted) {
		if (wanted.isEmpty()) return false;
		List<String> found = SkillCatalog.find(text);
		return wanted.stream().anyMatch(skill -> found.contains(skill) || SkillCatalog.locate(text, skill).isPresent());
	}

	private static long mentions(Entry project, List<String> wanted) {
		Set<String> used = new LinkedHashSet<>();
		project.technologies().forEach(name -> used.add(key(name)));
		return wanted.stream().filter(skill -> used.contains(key(skill))
				|| project.bullets().stream().anyMatch(point -> names(point, List.of(skill)))).count();
	}

	/** "Jun 2024 - Present" for 2024-06 and Present. Anything else is printed as the candidate confirmed it. */
	static String dates(String start, String end) {
		return join(" - ", date(start), date(end));
	}

	private static String date(String value) {
		String text = clean(value);
		if (text == null) return null;
		Matcher month = YEAR_MONTH.matcher(text);
		return month.matches() ? MONTHS[Integer.parseInt(month.group(2)) - 1] + " " + month.group(1) : text;
	}

	/** A link as people print it, without "https://". */
	private static String bare(String link) {
		String text = clean(link);
		return text == null ? null : text.replaceFirst("^https?://(?:www\\.)?", "").replaceFirst("/$", "");
	}

	private static String key(String skill) {
		return SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT);
	}

	private static String join(String separator, String... parts) {
		return String.join(separator, Arrays.stream(parts).map(CvTailor::clean).filter(Objects::nonNull).toList());
	}

	private static <T> Stream<T> list(List<T> items) {
		return items == null ? Stream.empty() : items.stream().filter(Objects::nonNull);
	}

	@SafeVarargs
	private static List<String> strings(List<String>... lists) {
		return Arrays.stream(lists).flatMap(CvTailor::list).map(CvTailor::clean).filter(Objects::nonNull).distinct().toList();
	}

	private static String blankToNull(String text) {
		return text.isEmpty() ? null : text;
	}

	private static String clean(String value) {
		return value == null || value.isBlank() ? null : value.strip().replaceAll("\\s+", " ");
	}
}
