package com.lumio.resume.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.lumio.common.skills.SkillCatalog;

/**
 * Deterministic internal heuristic over candidate-confirmed resume facts. It
 * never asks for anything the candidate has not done, and it gives no credit for
 * listing more skills than the resume can show.
 */
public final class ReadinessRubric {

	public static final String VERSION = "readiness-v1";

	/** Kept equal to the row for {@link #VERSION} in {@code readiness_rubrics}. */
	public static final int PARSEABILITY = 20;
	public static final int SKILLS = 25;
	public static final int EVIDENCE = 20;
	public static final int KEYWORDS = 15;
	public static final int EDUCATION = 10;
	public static final int WRITING = 10;

	private static final Set<String> ACTION_VERBS = Set.of("achieved", "added", "analysed", "analyzed", "architected",
			"automated", "built", "collaborated", "configured", "contributed", "coordinated", "created", "debugged",
			"delivered", "deployed", "designed", "developed", "documented", "drove", "engineered", "established",
			"fixed", "implemented", "improved", "increased", "integrated", "launched", "led", "maintained", "managed",
			"mentored", "migrated", "modelled", "modeled", "optimised", "optimized", "organised", "organized", "owned",
			"planned", "presented", "reduced", "refactored", "researched", "resolved", "reviewed", "shipped",
			"simplified", "supported", "tested", "trained", "wrote");
	private static final Pattern FIRST_PERSON = Pattern.compile("\\b(I|me|my|we|our)\\b");
	private static final int LISTED_SKILL_TARGET = 6;

	public record Entry(String title, List<String> bullets, List<String> technologies) { }

	public record Study(String degree, String institution, String startDate, String endDate) { }

	public record Facts(boolean hasName, boolean hasEmail, boolean textReadable, List<Study> education,
			List<Entry> experience, List<Entry> projects, List<String> skills, List<String> dates) { }

	/** {@code jobSkills} is null when no target job is selected. */
	public record Input(Facts facts, List<String> jobSkills) { }

	public record Deduction(String key, String message, String evidence) { }

	/** {@code percent} is null when the dimension cannot be assessed. */
	public record Dimension(String key, String name, int weight, Integer percent, List<String> positives,
			List<Deduction> deductions) { }

	public record Report(String version, Integer total, List<Dimension> dimensions) { }

	public Report assess(Input input) {
		Facts facts = input.facts();
		List<Dimension> dimensions = List.of(parseability(facts), skills(facts), evidence(facts),
				keywords(facts, input.jobSkills()), education(facts), writing(facts));
		int weight = dimensions.stream().filter(d -> d.percent() != null).mapToInt(Dimension::weight).sum();
		Integer total = weight == 0 ? null : (int) Math.round(dimensions.stream().filter(d -> d.percent() != null)
				.mapToDouble(d -> (double) d.weight() * d.percent()).sum() / weight);
		return new Report(VERSION, total, dimensions);
	}

	private Dimension parseability(Facts facts) {
		Notes notes = new Notes("parseability");
		int percent = 0;
		percent += notes.check(facts.textReadable(), 40, "Text could be read from your file.",
				"Text could not be read reliably. Export a text-based PDF or DOCX rather than a scan or image.");
		percent += notes.check(!facts.education().isEmpty(), 20, "An education section was recognised.",
				"No education section was recognised. Use a clear \"Education\" heading.");
		percent += notes.check(!facts.skills().isEmpty(), 20, "A skills section was recognised.",
				"No skills were recognised. Use a clear \"Skills\" heading.");
		percent += notes.check(!facts.experience().isEmpty() || !facts.projects().isEmpty(), 20,
				"Experience or projects were recognised.",
				"No experience or projects were recognised. Use clear headings for them.");
		return notes.dimension("Structure and readability", PARSEABILITY, percent);
	}

	private Dimension skills(Facts facts) {
		Notes notes = new Notes("skills");
		if (facts.skills().isEmpty()) {
			notes.deduct("List the skills you have actually used.", null);
			return notes.dimension("Skills backed by evidence", SKILLS, 0);
		}
		String described = described(facts);
		Set<String> used = new LinkedHashSet<>();
		all(facts).forEach(entry -> entry.technologies().forEach(t -> used.add(key(t))));
		List<String> unsupported = facts.skills().stream()
				.filter(skill -> !used.contains(key(skill))
						&& SkillCatalog.locate(described, SkillCatalog.canonical(skill)).isEmpty())
				.distinct().toList();
		long total = facts.skills().stream().map(ReadinessRubric::key).distinct().count();
		long supported = total - unsupported.stream().map(ReadinessRubric::key).distinct().count();
		if (supported > 0) notes.positive(supported + " of your skills appear in your experience or projects.");
		if (!unsupported.isEmpty()) {
			notes.deduct("These skills are listed but not shown in any experience or project. Say where you used them, or remove the ones you cannot discuss.",
					String.join(", ", unsupported.subList(0, Math.min(8, unsupported.size()))));
		}
		double percent = 40.0 * Math.min(total, LISTED_SKILL_TARGET) / LISTED_SKILL_TARGET + 60.0 * supported / total;
		return notes.dimension("Skills backed by evidence", SKILLS, (int) Math.round(percent));
	}

	private Dimension evidence(Facts facts) {
		Notes notes = new Notes("evidence");
		List<String> bullets = bullets(facts);
		if (bullets.isEmpty()) {
			notes.deduct("Describe what you did in each role or project, one point per line.", null);
			return notes.dimension("Experience and project detail", EVIDENCE, 0);
		}
		List<String> weak = bullets.stream().filter(bullet -> !specific(bullet)).toList();
		int strong = bullets.size() - weak.size();
		if (strong > 0) notes.positive(strong + (strong == 1 ? " point starts" : " points start") + " with what you did and gives enough detail.");
		weak.stream().limit(3).forEach(bullet -> notes.deduct(
				"Start with an action and say what you built or changed and how. Add a result only if it is true.", bullet));
		return notes.dimension("Experience and project detail", EVIDENCE, 100 * strong / bullets.size());
	}

	private Dimension keywords(Facts facts, List<String> jobSkills) {
		Notes notes = new Notes("keywords");
		if (jobSkills == null) {
			return new Dimension("keywords", "Match with a target job", KEYWORDS, null,
					List.of("Choose a job to compare its skills with your resume."), List.of());
		}
		if (jobSkills.isEmpty()) {
			return new Dimension("keywords", "Match with a target job", KEYWORDS, null,
					List.of("That listing names no recognised skills."), List.of());
		}
		Set<String> held = new LinkedHashSet<>();
		facts.skills().forEach(skill -> held.add(key(skill)));
		all(facts).forEach(entry -> entry.technologies().forEach(t -> held.add(key(t))));
		String described = described(facts);
		List<String> present = new ArrayList<>();
		List<String> absent = new ArrayList<>();
		for (String skill : jobSkills.stream().distinct().toList()) {
			boolean found = held.contains(key(skill))
					|| SkillCatalog.locate(described, SkillCatalog.canonical(skill)).isPresent();
			(found ? present : absent).add(skill);
		}
		if (!present.isEmpty()) notes.positive("Your resume shows: " + String.join(", ", present) + ".");
		if (!absent.isEmpty()) {
			notes.deduct("The job names skills your resume does not show. Add one only if you have really used it.",
					String.join(", ", absent));
		}
		return notes.dimension("Match with a target job", KEYWORDS, 100 * present.size() / (present.size() + absent.size()));
	}

	private Dimension education(Facts facts) {
		Notes notes = new Notes("education");
		if (facts.education().isEmpty()) {
			notes.deduct("Add your degree, institution and dates.", null);
			return notes.dimension("Education clarity", EDUCATION, 0);
		}
		Study study = facts.education().get(0);
		int met = notes.check(present(study.degree()), 1, "Your degree is stated.", "State your degree.")
				+ notes.check(present(study.institution()), 1, "Your institution is stated.", "State your institution.")
				+ notes.check(present(study.endDate()) || present(study.startDate()), 1, "Study dates are stated.",
						"Add your study or graduation dates.");
		return notes.dimension("Education clarity", EDUCATION, (int) Math.round(100.0 * met / 3));
	}

	private Dimension writing(Facts facts) {
		Notes notes = new Notes("writing");
		List<String> bullets = bullets(facts);
		if (bullets.isEmpty() && facts.dates().isEmpty()) {
			return new Dimension("writing", "Writing and consistency", WRITING, null,
					List.of("There is not enough text to assess."), List.of());
		}
		int percent = 100;
		var tooLong = bullets.stream().filter(b -> b.split("\\s+").length > 35).findFirst();
		if (tooLong.isPresent()) {
			notes.deduct("Shorten long points to one idea each.", tooLong.get());
			percent -= 30;
		}
		var personal = bullets.stream().filter(b -> FIRST_PERSON.matcher(b).find()).findFirst();
		if (personal.isPresent()) {
			notes.deduct("Drop \"I\", \"my\" and \"we\" from resume points.", personal.get());
			percent -= 25;
		}
		Set<String> seen = new LinkedHashSet<>();
		var repeated = bullets.stream().filter(b -> !seen.add(b.toLowerCase(Locale.ROOT))).findFirst();
		if (repeated.isPresent()) {
			notes.deduct("Remove repeated points.", repeated.get());
			percent -= 25;
		}
		long formats = facts.dates().stream().filter(d -> present(d) && !d.equalsIgnoreCase("Present"))
				.map(d -> d.replaceAll("[A-Za-z]+", "M").replaceAll("\\d", "9")).distinct().count();
		if (formats > 1) {
			notes.deduct("Write every date in the same format.", null);
			percent -= 20;
		}
		if (percent == 100) notes.positive("Points are concise and consistent.");
		return notes.dimension("Writing and consistency", WRITING, Math.max(0, percent));
	}

	private static boolean specific(String bullet) {
		String[] words = bullet.strip().split("\\s+");
		return words.length >= 6 && ACTION_VERBS.contains(words[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z]", ""));
	}

	private static List<Entry> all(Facts facts) {
		List<Entry> entries = new ArrayList<>(facts.experience());
		entries.addAll(facts.projects());
		return entries;
	}

	private static List<String> bullets(Facts facts) {
		return all(facts).stream().flatMap(e -> e.bullets().stream()).filter(ReadinessRubric::present).toList();
	}

	private static String described(Facts facts) {
		StringBuilder text = new StringBuilder();
		all(facts).forEach(entry -> {
			if (entry.title() != null) text.append(entry.title()).append('\n');
			entry.bullets().forEach(bullet -> text.append(bullet).append('\n'));
		});
		return text.toString();
	}

	private static String key(String skill) {
		return SkillCatalog.canonical(skill).toLowerCase(Locale.ROOT);
	}

	private static boolean present(String value) {
		return value != null && !value.isBlank();
	}

	private static final class Notes {
		private final String dimension;
		private final List<String> positives = new ArrayList<>();
		private final List<Deduction> deductions = new ArrayList<>();

		private Notes(String dimension) {
			this.dimension = dimension;
		}

		private int check(boolean met, int points, String positive, String deduction) {
			if (met) positives.add(positive);
			else deduct(deduction, null);
			return met ? points : 0;
		}

		private void positive(String message) {
			positives.add(message);
		}

		private void deduct(String message, String evidence) {
			deductions.add(new Deduction(dimension + ":" + hash(message + "\n" + evidence), message, evidence));
		}

		private Dimension dimension(String name, int weight, int percent) {
			return new Dimension(dimension, name, weight, percent, List.copyOf(positives), List.copyOf(deductions));
		}

		private static String hash(String value) {
			try {
				return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
						.digest(value.getBytes(StandardCharsets.UTF_8))).substring(0, 24);
			}
			catch (NoSuchAlgorithmException exception) {
				throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
			}
		}
	}
}
