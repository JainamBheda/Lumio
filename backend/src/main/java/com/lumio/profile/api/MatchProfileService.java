package com.lumio.profile.api;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.auth.api.AccountIdentityService;
import com.lumio.common.events.CandidateFactsChanged;
import com.lumio.common.matching.CandidateFacts;
import com.lumio.common.skills.SkillCatalog;
import com.lumio.profile.domain.AchievementExtractor;
import com.lumio.profile.domain.ExperienceCalculator;
import com.lumio.profile.domain.MatchOverrides;
import com.lumio.profile.domain.Seniority;
import com.lumio.profile.infrastructure.CandidateProfileEntity;
import com.lumio.profile.infrastructure.CandidateProfileRepository;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The profile that matching and outreach read: confirmed resume facts, with the values derived from them
 * (years of experience, seniority, achievements), plus what the candidate changed.
 *
 * <p>Derived values are computed on every read, so a new resume confirmation shows at once; only the
 * candidate's own changes are stored. Unconfirmed parser output is never used.
 */
@Service
public class MatchProfileService {

	public static final String FROM_RESUME = "RESUME";
	public static final String FROM_CANDIDATE = "CANDIDATE";
	private static final int MAX_SKILLS = 100;

	public record Skill(String name, String source, Integer months) { }

	/**
	 * {@code months} is what matching uses: the candidate's figure when {@code edited}, else the resume's.
	 * Null means unknown. Internships are counted separately and never added to {@code months}.
	 */
	public record Experience(Integer months, boolean edited, Integer resumeMonths, int internshipMonths,
			int undatedEntries) { }

	public record Achievement(String id, String text, String origin, List<String> metrics, boolean hidden,
			boolean added) { }

	public record MatchProfile(boolean resumeConfirmed, List<String> targetTitles, List<Skill> skills,
			Experience experience, String seniority, boolean seniorityEdited, List<String> locations,
			List<String> workModes, List<Achievement> achievements) { }

	/** The whole editable profile. Leaving a number or level null keeps the value read from the resume. */
	public record SaveRequest(
			@NotNull @Size(max = 10) List<@NotBlank @Size(max = 80) String> targetTitles,
			@NotNull @Size(max = 80) List<@NotBlank @Size(max = 60) String> skills,
			@Min(0) @Max(720) Integer experienceMonths,
			@Pattern(regexp = "STUDENT|ENTRY|JUNIOR|MID|SENIOR") String seniority,
			@NotNull @Size(max = 5) List<@NotBlank @Size(max = 80) String> locations,
			@NotNull @Size(max = 3) List<@NotNull @Pattern(regexp = "ONSITE|HYBRID|REMOTE") String> workModes,
			@NotNull @Size(max = 40) List<@NotNull @Pattern(regexp = "[0-9a-f]{12}") String> hiddenAchievements,
			@NotNull @Size(max = 10) List<@NotBlank @Size(max = 300) String> addedAchievements) { }

	/** Everything read from the confirmed resume, before the candidate's changes. */
	private record Resume(boolean confirmed, List<String> listed, List<String> applied, boolean hasExperienceEntries,
			boolean hasProjects, ExperienceCalculator.Result experience, List<AchievementExtractor.Line> lines) {

		Integer months() {
			if (!confirmed) return null;
			// Undated roles make the total unknowable; no roles at all is a real zero.
			return experience.datedEntries() > 0 || !hasExperienceEntries ? experience.professionalMonths() : null;
		}
	}

	private final AccountIdentityService identity;
	private final CandidateProfileRepository profiles;
	private final ObjectMapper mapper;
	private final Clock clock;
	private final ApplicationEventPublisher events;
	private final ExperienceCalculator calculator = new ExperienceCalculator();
	private final AchievementExtractor extractor = new AchievementExtractor();

	public MatchProfileService(AccountIdentityService identity, CandidateProfileRepository profiles, ObjectMapper mapper,
			Clock clock, ApplicationEventPublisher events) {
		this.identity = identity;
		this.profiles = profiles;
		this.mapper = mapper;
		this.clock = clock;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public MatchProfile get(String email) {
		UUID owner = identity.requireUserId(email);
		CandidateProfileEntity profile = profiles.findById(owner).orElseGet(() -> new CandidateProfileEntity(owner));
		return view(profile, resume(profile), overrides(profile));
	}

	@Transactional
	public MatchProfile save(String email, SaveRequest request) {
		UUID owner = identity.requireUserId(email);
		CandidateProfileEntity profile = profiles.findById(owner).orElseGet(() -> new CandidateProfileEntity(owner));
		Resume resume = resume(profile);

		Map<String, String> fromResume = skillNames(resume);
		Map<String, String> wanted = new LinkedHashMap<>();
		request.skills().forEach(skill -> put(wanted, skill));
		List<String> added = wanted.entrySet().stream().filter(e -> !fromResume.containsKey(e.getKey()))
				.map(Map.Entry::getValue).toList();
		List<String> removed = fromResume.entrySet().stream().filter(e -> !wanted.containsKey(e.getKey()))
				.map(Map.Entry::getValue).toList();

		Integer resumeMonths = resume.months();
		Integer months = request.experienceMonths() == null || request.experienceMonths().equals(resumeMonths)
				? null : request.experienceMonths();
		String derivedLevel = seniority(profile, months != null ? months : resumeMonths, null).name();
		String level = request.seniority() == null || request.seniority().equals(derivedLevel) ? null : request.seniority();

		List<String> addedLines = distinct(request.addedAchievements(), 10);
		Set<String> known = new LinkedHashSet<>();
		extractor.extract(resume.lines()).forEach(a -> known.add(a.id()));
		addedLines.forEach(line -> known.add(AchievementExtractor.id(line)));
		List<String> hidden = request.hiddenAchievements().stream().filter(known::contains).distinct().toList();

		var overrides = new MatchOverrides(added, removed, months, level, hidden, addedLines);
		profile.updateMatching(distinct(request.targetTitles(), 10).toArray(String[]::new),
				request.workModes().stream().distinct().toArray(String[]::new),
				distinct(request.locations(), 5).toArray(String[]::new), mapper.valueToTree(overrides));
		profiles.save(profile);
		events.publishEvent(new CandidateFactsChanged(owner));
		return view(profile, resume, overrides);
	}

	/** The server-side part of the getting-started checklist on Apply Jobs. */
	public record Checklist(boolean resumeConfirmed, boolean dismissed) { }

	@Transactional(readOnly = true)
	public Checklist checklist(String email) {
		UUID owner = identity.requireUserId(email);
		CandidateProfileEntity profile = profiles.findById(owner).orElseGet(() -> new CandidateProfileEntity(owner));
		return new Checklist(resume(profile).confirmed(), profile.checklistDismissedAt() != null);
	}

	@Transactional
	public Checklist dismissChecklist(String email, boolean dismissed) {
		UUID owner = identity.requireUserId(email);
		CandidateProfileEntity profile = profiles.findById(owner).orElseGet(() -> new CandidateProfileEntity(owner));
		profile.checklistDismissedAt(dismissed ? clock.instant() : null);
		profiles.save(profile);
		return new Checklist(resume(profile).confirmed(), dismissed);
	}

	/**
	 * One confirmed result an outreach email may cite, as the candidate confirmed it. {@code kind} is EXPERIENCE,
	 * PROJECT, ACHIEVEMENT or ADDED; {@code place} is the employer, project or awarding body when known.
	 */
	public record Win(String text, String kind, String place, List<String> metrics) { }

	/**
	 * A job or project of the confirmed CV: the role held (jobs only), the technologies named for it that are still among
	 * the candidate's skills, and what they wrote about it that isn't already one of their results.
	 */
	public record Place(String name, boolean workplace, String role, List<String> skills, List<String> lines) { }

	/**
	 * What an outreach email may say about the candidate: confirmed resume facts and the candidate's own changes,
	 * never unconfirmed parser output. Achievements the candidate hid are left out; measurable ones come first.
	 */
	public record OutreachProfile(boolean resumeConfirmed, String fullName, String degree, String fieldOfStudy,
			String institution, Integer graduationYear, Integer experienceMonths, List<String> skills, List<Win> wins,
			List<String> employers, List<String> roles, List<String> projects, List<Place> places,
			List<String> targetRoles) { }

	/** By account id, for drafting in the background. */
	@Transactional(readOnly = true)
	public OutreachProfile outreachProfile(UUID owner) {
		CandidateProfileEntity profile = profiles.findById(owner).orElseGet(() -> new CandidateProfileEntity(owner));
		Resume resume = resume(profile);
		MatchProfile view = view(profile, resume, overrides(profile));
		JsonNode data = profile.verifiedResumeFacts() == null ? null : profile.verifiedResumeFacts().path("data");
		List<String> employers = new ArrayList<>();
		List<String> roles = new ArrayList<>();
		List<String> projects = new ArrayList<>();
		if (resume.confirmed() && data != null) {
			data.path("experience").forEach(entry -> {
				String company = text(entry.path("company"));
				String designation = text(entry.path("designation"));
				if (company != null) employers.add(company);
				if (designation != null) roles.add(designation);
			});
			data.path("projects").forEach(entry -> {
				String name = text(entry.path("name"));
				if (name != null) projects.add(name);
			});
		}
		List<String> knownEmployers = distinct(employers, 10);
		List<Place> places = resume.confirmed() && data != null ? places(data, view) : List.of();
		List<Win> wins = view.achievements().stream().filter(achievement -> !achievement.hidden()).limit(12)
				.map(achievement -> win(achievement, knownEmployers)).toList();
		return new OutreachProfile(resume.confirmed(), profile.fullName(), profile.degree(), profile.fieldOfStudy(),
				profile.institution(), profile.graduationYear(), view.experience().months(),
				view.skills().stream().map(Skill::name).limit(40).toList(), wins, knownEmployers, distinct(roles, 10),
				distinct(projects, 10), places, List.of(profile.targetRoles()));
	}

	/** The jobs and projects of the confirmed CV, jobs first. Lines the candidate hid as results stay out. */
	private static List<Place> places(JsonNode data, MatchProfile view) {
		Set<String> known = new HashSet<>();
		view.achievements().forEach(achievement -> known.add(achievement.id()));
		Set<String> skills = new HashSet<>();
		view.skills().forEach(skill -> skills.add(SkillCatalog.canonical(skill.name()).toLowerCase(Locale.ROOT)));
		List<Place> places = new ArrayList<>();
		data.path("experience").forEach(entry -> {
			List<String> lines = new ArrayList<>(texts(entry.path("responsibilities")));
			place(places, text(entry.path("company")), true, text(entry.path("designation")), lines, entry, skills, known);
		});
		data.path("projects").forEach(entry -> {
			List<String> lines = new ArrayList<>(texts(entry.path("contributions")));
			String description = text(entry.path("description"));
			if (description != null) lines.add(description);
			place(places, text(entry.path("name")), false, null, lines, entry, skills, known);
		});
		return places.stream().limit(12).toList();
	}

	private static void place(List<Place> places, String name, boolean workplace, String role, List<String> lines,
			JsonNode entry, Set<String> skills, Set<String> known) {
		if (name == null) return;
		places.add(new Place(name, workplace, role,
				distinct(texts(entry.path("technologies")), 20).stream()
						.filter(skill -> skills.contains(SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT))).limit(12).toList(),
				lines.stream().map(line -> line.strip().replaceAll("\\s+", " "))
						.filter(line -> !line.isEmpty() && line.length() <= AchievementExtractor.MAX_LENGTH
								&& !known.contains(AchievementExtractor.id(line)))
						.distinct().limit(4).toList()));
	}

	/** The email style the candidate chose last, or null. */
	@Transactional(readOnly = true)
	public String outreachStyle(UUID owner) {
		return profiles.findById(owner).map(CandidateProfileEntity::outreachStyle).orElse(null);
	}

	/** Remembers the style; the outreach module validates the name and the database checks it. */
	@Transactional
	public void saveOutreachStyle(UUID owner, String style) {
		CandidateProfileEntity profile = profiles.findById(owner).orElseGet(() -> new CandidateProfileEntity(owner));
		profile.outreachStyle(style);
		profiles.save(profile);
	}

	/** Reads the origin line this class writes in {@link #resume}: "Experience · Role at Employer", "Project · Name"... */
	private static Win win(Achievement achievement, List<String> employers) {
		String origin = achievement.origin() == null ? "" : achievement.origin();
		int dot = origin.indexOf(" · ");
		String head = dot < 0 ? origin : origin.substring(0, dot);
		String rest = dot < 0 ? null : origin.substring(dot + 3).strip();
		String kind = achievement.added() ? "ADDED" : switch (head) {
			case "Experience" -> "EXPERIENCE";
			case "Project" -> "PROJECT";
			default -> "ACHIEVEMENT";
		};
		String place = null;
		if (rest != null && !rest.isEmpty()) {
			if ("EXPERIENCE".equals(kind)) {
				int at = rest.lastIndexOf(" at ");
				if (at >= 0) place = rest.substring(at + 4).strip();
				else if (employers.stream().anyMatch(rest::equalsIgnoreCase)) place = rest;
			}
			else place = rest;
		}
		return new Win(achievement.text(), kind, place, achievement.metrics());
	}

	/** What matching compares with a listing: the onboarding profile, confirmed facts and the candidate's changes. */
	@Transactional(readOnly = true)
	public CandidateFacts candidateFacts(String email) {
		return candidateFacts(identity.requireUserId(email));
	}

	/** The same, by account id, for background work that has no signed-in request. */
	@Transactional(readOnly = true)
	public CandidateFacts candidateFacts(UUID owner) {
		CandidateProfileEntity profile = profiles.findById(owner).orElseGet(() -> new CandidateProfileEntity(owner));
		Resume resume = resume(profile);
		MatchOverrides overrides = overrides(profile);
		Set<String> removed = keys(overrides.removedSkills());
		List<String> listed = new ArrayList<>(resume.listed().stream().filter(s -> !removed.contains(key(s))).toList());
		listed.addAll(overrides.addedSkills());
		List<String> applied = resume.applied().stream().filter(s -> !removed.contains(key(s))).toList();
		Integer months = overrides.experienceMonths() != null ? overrides.experienceMonths() : resume.months();
		return new CandidateFacts(profile.graduationYear(), profile.degree(), profile.fieldOfStudy(),
				profile.experienceBand(), profile.location(), List.of(profile.targetRoles()),
				List.of(profile.employmentTypes()), List.of(profile.preferredWorkModes()),
				listed.stream().distinct().limit(MAX_SKILLS).toList(), applied.stream().distinct().limit(MAX_SKILLS).toList(),
				resume.hasExperienceEntries() || resume.hasProjects(), months, resume.experience().skillMonths(),
				seniority(profile, months, overrides.seniority()).name(), locations(profile));
	}

	private MatchProfile view(CandidateProfileEntity profile, Resume resume, MatchOverrides overrides) {
		Set<String> removed = keys(overrides.removedSkills());
		Map<String, Integer> monthsBySkill = new LinkedHashMap<>();
		resume.experience().skillMonths().forEach((name, months) -> monthsBySkill.put(key(name), months));
		List<Skill> skills = new ArrayList<>();
		skillNames(resume).forEach((key, name) -> {
			if (!removed.contains(key)) skills.add(new Skill(name, FROM_RESUME, monthsBySkill.get(key)));
		});
		overrides.addedSkills().forEach(name -> skills.add(new Skill(name, FROM_CANDIDATE, monthsBySkill.get(key(name)))));

		Integer resumeMonths = resume.months();
		boolean monthsEdited = overrides.experienceMonths() != null;
		var experience = new Experience(monthsEdited ? overrides.experienceMonths() : resumeMonths, monthsEdited,
				resumeMonths, resume.experience().internshipMonths(), resume.experience().undatedEntries());

		Set<String> hidden = Set.copyOf(overrides.hiddenAchievements());
		List<Achievement> achievements = new ArrayList<>();
		extractor.extract(resume.lines()).forEach(a -> achievements.add(
				new Achievement(a.id(), a.text(), a.origin(), a.metrics(), hidden.contains(a.id()), false)));
		overrides.addedAchievements().forEach(text -> {
			String id = AchievementExtractor.id(text);
			achievements.add(new Achievement(id, text, "Added by you", AchievementExtractor.metrics(text),
					hidden.contains(id), true));
		});

		return new MatchProfile(resume.confirmed(), List.of(profile.targetRoles()), List.copyOf(skills), experience,
				seniority(profile, experience.months(), overrides.seniority()).name(), overrides.seniority() != null,
				locations(profile), List.of(profile.preferredWorkModes()), List.copyOf(achievements));
	}

	private Resume resume(CandidateProfileEntity profile) {
		JsonNode facts = profile.verifiedResumeFacts();
		JsonNode data = facts == null ? null : facts.path("data");
		if (data == null || data.isMissingNode() || !data.isObject() || data.isEmpty()) {
			return new Resume(false, List.of(), List.of(), false, false, ExperienceCalculator.Result.none(), List.of());
		}
		List<String> listed = texts(data.path("skills"));
		List<String> applied = new ArrayList<>();
		List<ExperienceCalculator.Entry> entries = new ArrayList<>();
		List<AchievementExtractor.Line> lines = new ArrayList<>();

		data.path("achievements").forEach(entry -> {
			String title = text(entry.path("title"));
			String description = text(entry.path("description"));
			String line = title == null ? description : description == null ? title : title + ": " + description;
			String organization = text(entry.path("organization"));
			lines.add(new AchievementExtractor.Line(line, organization == null ? "Achievement" : "Achievement · " + organization, true));
		});
		data.path("experience").forEach(entry -> {
			List<String> technologies = texts(entry.path("technologies"));
			applied.addAll(technologies);
			entries.add(new ExperienceCalculator.Entry(text(entry.path("designation")), text(entry.path("employmentType")),
					text(entry.path("startDate")), text(entry.path("endDate")), technologies));
			String origin = origin(text(entry.path("designation")), text(entry.path("company")));
			texts(entry.path("accomplishments")).forEach(line -> lines.add(new AchievementExtractor.Line(line, origin, true)));
			texts(entry.path("responsibilities")).forEach(line -> lines.add(new AchievementExtractor.Line(line, origin, false)));
		});
		data.path("projects").forEach(entry -> {
			applied.addAll(texts(entry.path("technologies")));
			String name = text(entry.path("name"));
			String origin = name == null ? "Project" : "Project · " + name;
			Consumer<String> add = line -> lines.add(new AchievementExtractor.Line(line, origin, false));
			texts(entry.path("contributions")).forEach(add);
			String description = text(entry.path("description"));
			if (description != null) add.accept(description);
		});

		YearMonth today = YearMonth.now(clock.withZone(ZoneOffset.UTC));
		return new Resume(true, listed, applied, !data.path("experience").isEmpty(), !data.path("projects").isEmpty(),
				calculator.calculate(entries, today), lines);
	}

	private MatchOverrides overrides(CandidateProfileEntity profile) {
		JsonNode stored = profile.matchOverrides();
		if (stored == null || !stored.isObject() || stored.isEmpty()) return MatchOverrides.none();
		try {
			return mapper.treeToValue(stored, MatchOverrides.class);
		}
		catch (RuntimeException unreadable) {
			// A shape from an older release: start again from the resume rather than fail the page.
			return MatchOverrides.none();
		}
	}

	/** The candidate's chosen level, else the level their years of experience suggest. */
	private Seniority seniority(CandidateProfileEntity profile, Integer months, String override) {
		if (override != null) return Seniority.valueOf(override);
		boolean studying = profile.graduationYear() != null
				&& profile.graduationYear() > YearMonth.now(clock.withZone(ZoneOffset.UTC)).getYear();
		return Seniority.fromExperience(months == null ? 0 : months, studying);
	}

	private static List<String> locations(CandidateProfileEntity profile) {
		List<String> preferred = List.of(profile.preferredLocations());
		if (!preferred.isEmpty()) return preferred;
		return profile.location() == null || profile.location().isBlank() ? List.of() : List.of(profile.location());
	}

	/** Resume skills by lower-case catalog name, in resume order: the skills section first, then technologies. */
	private static Map<String, String> skillNames(Resume resume) {
		Map<String, String> names = new LinkedHashMap<>();
		resume.listed().forEach(skill -> put(names, skill));
		resume.applied().forEach(skill -> put(names, skill));
		return names;
	}

	private static void put(Map<String, String> names, String skill) {
		String name = SkillCatalog.canonical(skill);
		if (!name.isBlank()) names.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
	}

	private static String key(String skill) {
		return SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT);
	}

	private static Set<String> keys(List<String> skills) {
		Set<String> keys = new LinkedHashSet<>();
		skills.forEach(skill -> keys.add(key(skill)));
		return keys;
	}

	private static List<String> distinct(List<String> values, int limit) {
		Map<String, String> unique = new LinkedHashMap<>();
		values.stream().map(String::strip).filter(v -> !v.isEmpty())
				.forEach(v -> unique.putIfAbsent(v.toLowerCase(Locale.ROOT), v));
		return unique.values().stream().limit(limit).toList();
	}

	private static String origin(String designation, String company) {
		if (designation != null && company != null) return "Experience · " + designation + " at " + company;
		if (company != null) return "Experience · " + company;
		return designation == null ? "Experience" : "Experience · " + designation;
	}

	private static String text(JsonNode node) {
		if (node == null || !node.isTextual()) return null;
		String value = node.asString().strip();
		return value.isEmpty() ? null : value;
	}

	private static List<String> texts(JsonNode array) {
		List<String> values = new ArrayList<>();
		if (array != null && array.isArray()) array.forEach(node -> {
			String value = text(node);
			if (value != null) values.add(value);
		});
		return values;
	}
}
