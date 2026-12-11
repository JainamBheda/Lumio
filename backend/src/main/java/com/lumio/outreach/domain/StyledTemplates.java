package com.lumio.outreach.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Writes a styled application email from {@link OutreachFacts} alone, with no model and no placeholders. Used when AI
 * is off, not consented to, or its draft failed the grounding check. Every sentence either restates a confirmed fact
 * or says nothing factual ("I'd be glad to talk about the role").
 */
public final class StyledTemplates {

	/** Sentences that claim nothing, added when an email would be shorter than its style asks. */
	private static final List<String> FILLERS = List.of(
			"I'd be glad to walk you through any of this work in more detail.",
			"I'm looking for a team where I can keep learning while shipping work that people use.",
			"Thank you for reading, and for considering my application.",
			"If the role has already been filled, I'd still be grateful to hear about similar openings on the team.");
	private static final Set<String> VERBS = Set.of("built", "led", "won", "made", "ran", "wrote", "cut", "grew", "set",
			"drove", "shipped", "designed", "developed", "created", "implemented", "launched", "reduced", "increased",
			"improved", "automated", "migrated", "delivered", "optimised", "optimized", "mentored", "managed", "analysed",
			"analyzed", "trained", "deployed", "published", "organised", "organized", "redesigned", "rebuilt", "added",
			"tested", "scaled", "secured", "raised", "saved", "cleaned", "modelled", "modeled", "contributed",
			"co-founded", "founded", "presented", "taught", "researched", "integrated", "refactored", "streamlined", "closed",
			"moved", "brought", "handled", "coordinated", "ported", "documented", "audited", "negotiated", "onboarded");
	private static final Pattern ACRONYM_START = Pattern.compile("^[A-Z]{2,}|^[A-Z][a-z]*[A-Z]");

	public DraftText write(EmailStyle style, OutreachFacts facts) {
		Body body = switch (style) {
			case GAP_PROOF -> gapProof(facts);
			case STRAIGHT_PITCH -> straightPitch(facts);
			case FIELD_NOTE -> fieldNote(facts);
			case THREE_WINS -> threeWins(facts);
			case FOUR_LINES -> fourLines(facts);
		};
		body.fit(style.minWords(), style.maxWords(), style == EmailStyle.FOUR_LINES ? List.of() : FILLERS);
		return new DraftText(subject(style, facts), body.render());
	}

	private static String subject(EmailStyle style, OutreachFacts f) {
		String name = present(f.candidateName()) ? " – " + f.candidateName() : "";
		return switch (style) {
			case GAP_PROOF -> f.matchedSkills().isEmpty() ? "Application for " + f.jobTitle() + name
					: join(f.matchedSkills().stream().limit(2).toList()) + " for your " + f.jobTitle() + " role";
			case STRAIGHT_PITCH -> "Application for " + f.jobTitle() + name;
			case FIELD_NOTE -> "About your " + f.jobTitle() + " listing";
			case THREE_WINS -> f.jobTitle() + ": three things I'd bring";
			case FOUR_LINES -> f.jobTitle() + name;
		};
	}

	private static Body gapProof(OutreachFacts f) {
		Body body = new Body(greeting(f), signOff(f));
		List<String> need = f.matchedSkills().stream().limit(2).toList();
		OutreachFacts.Win proof = bestWin(f, need);
		List<Line> opening = new ArrayList<>();
		if (need.isEmpty()) opening.add(Line.keep("I'm writing about the " + f.jobTitle() + " role at " + f.company() + "."));
		else opening.add(Line.keep("Your " + f.jobTitle() + " listing asks for " + join(need) + "."));
		if (proof != null) opening.add(Line.keep(winSentence(proof, "Here is one example: ")));
		else if (!need.isEmpty()) {
			opening.add(Line.keep("I work with " + join(need) + (f.projects().isEmpty() ? "."
					: ", and I'd be glad to talk you through my project " + f.projects().get(0) + ".")));
		}
		body.paragraph(opening);

		List<Line> background = new ArrayList<>();
		background.add(Line.keep(intro(f)));
		experience(f).ifPresent(line -> background.add(Line.drop(line, 3)));
		body.paragraph(background);

		List<Line> more = new ArrayList<>();
		List<String> others = f.skills().stream().filter(skill -> !need.contains(skill)).limit(4).toList();
		if (!others.isEmpty()) more.add(Line.drop((need.isEmpty() ? "I work with " : "I also work with ") + join(others) + ".", 4));
		f.wins().stream().filter(win -> win != proof).findFirst()
				.ifPresent(win -> more.add(Line.drop(winSentence(win, "Another result: "), 5)));
		body.paragraph(more);
		body.fillHere();
		body.paragraph(List.of(Line.keep("I'd welcome a short conversation about how I could help the " + f.company()
				+ " team with this work.")));
		return body;
	}

	private static Body straightPitch(OutreachFacts f) {
		Body body = new Body(greeting(f), signOff(f));
		body.paragraph(List.of(Line.keep("I'm writing to apply for the " + f.jobTitle() + " role at " + f.company() + "."),
				Line.keep(intro(f))));
		List<Line> record = new ArrayList<>();
		experience(f).ifPresent(line -> record.add(Line.drop(line, 3)));
		List<OutreachFacts.Win> wins = f.wins().stream().limit(2).toList();
		for (int i = 0; i < wins.size(); i++) {
			record.add(i == 0 ? Line.keep(winSentence(wins.get(i), "One result I'm proud of: "))
					: Line.drop(winSentence(wins.get(i), "Another: "), 5));
		}
		body.paragraph(record);
		List<String> fit = f.matchedSkills().isEmpty() ? f.skills().stream().limit(4).toList()
				: f.matchedSkills().stream().limit(4).toList();
		if (!fit.isEmpty()) {
			body.paragraph(List.of(Line.drop(f.matchedSkills().isEmpty() ? "My main skills are " + join(fit) + "."
					: "The skills your listing asks for that I bring are " + join(fit) + ".", 4)));
		}
		body.fillHere();
		body.paragraph(List.of(Line.keep("This role is the kind of work I want to do next, and I'd value the chance to "
				+ "talk about it.")));
		return body;
	}

	private static Body fieldNote(OutreachFacts f) {
		Body body = new Body(greeting(f), signOff(f));
		String opening = f.observation() != null
				? "Your " + f.jobTitle() + " listing says: \"" + f.observation() + "\" That caught my attention because it's "
						+ "close to the work I want to do."
				: "Your " + f.jobTitle() + " listing at " + f.company() + " caught my attention because it's close to the work "
						+ "I want to do.";
		body.paragraph(List.of(Line.keep(opening)));
		List<Line> story = new ArrayList<>();
		List<OutreachFacts.Win> wins = f.wins().stream().limit(2).toList();
		for (int i = 0; i < wins.size(); i++) {
			story.add(i == 0 ? Line.keep(winSentence(wins.get(i), "The closest thing I've done: "))
					: Line.drop(winSentence(wins.get(i), "And: "), 5));
		}
		if (wins.isEmpty() && !f.projects().isEmpty()) {
			story.add(Line.keep("The closest thing I've worked on is my project " + f.projects().get(0) + "."));
		}
		body.paragraph(story);
		List<Line> background = new ArrayList<>();
		background.add(Line.keep(intro(f)));
		experience(f).ifPresent(line -> background.add(Line.drop(line, 3)));
		List<String> skills = (f.matchedSkills().isEmpty() ? f.skills() : f.matchedSkills()).stream().limit(4).toList();
		if (!skills.isEmpty()) background.add(Line.drop("I work with " + join(skills) + ".", 4));
		body.paragraph(background);
		body.fillHere();
		body.paragraph(List.of(Line.keep("Could we find time for a short call about the role?")));
		return body;
	}

	private static Body threeWins(OutreachFacts f) {
		Body body = new Body(greeting(f), signOff(f));
		body.paragraph(List.of(Line.keep(intro(f)), Line.keep("I'm applying for the " + f.jobTitle() + " role at "
				+ f.company() + ". Three things I'd bring:")));
		List<String> bullets = new ArrayList<>();
		f.wins().stream().limit(3).forEach(win -> bullets.add(sentence(win.text())));
		for (String project : f.projects()) {
			if (bullets.size() >= 3) break;
			bullets.add("My project " + project + ".");
		}
		List<String> skills = (f.matchedSkills().isEmpty() ? f.skills() : f.matchedSkills());
		// One skill per line when they fit, two when there are more skills than lines left.
		int per = skills.size() > 3 - bullets.size() ? 2 : 1;
		for (int i = 0; bullets.size() < 3 && i < skills.size(); i += per) {
			bullets.add("Hands-on work with " + join(skills.subList(i, Math.min(skills.size(), i + per))) + ".");
		}
		body.bullets(bullets);
		List<Line> close = new ArrayList<>();
		experience(f).ifPresent(line -> close.add(Line.drop(line, 3)));
		close.add(Line.keep("I'd be glad to talk about how I could help the " + f.company() + " team."));
		body.fillHere();
		body.paragraph(close);
		return body;
	}

	private static Body fourLines(OutreachFacts f) {
		Body body = new Body(greeting(f), present(f.candidateName()) ? "Thanks,\n" + f.candidateName() : "Thanks");
		List<Line> lines = new ArrayList<>();
		lines.add(Line.keep(present(f.candidateName())
				? "I'm " + f.candidateName() + (degreeClause(f).isEmpty() ? "" : ", " + degreeClause(f))
						+ ", and I'd like to apply for the " + f.jobTitle() + " role at " + f.company() + "."
				: "I'd like to apply for the " + f.jobTitle() + " role at " + f.company() + "."));
		OutreachFacts.Win best = bestWin(f, f.matchedSkills().stream().limit(2).toList());
		if (best != null) lines.add(Line.drop(winSentence(best, ""), 2));
		else experience(f).ifPresent(line -> lines.add(Line.drop(line, 2)));
		List<String> skills = (f.matchedSkills().isEmpty() ? f.skills() : f.matchedSkills()).stream().limit(3).toList();
		if (!skills.isEmpty()) lines.add(Line.drop("I work with " + join(skills) + ".", 3));
		lines.add(Line.keep("Could we find a few minutes to talk about the role?"));
		body.paragraph(lines);
		if (best != null) experience(f).ifPresent(line -> body.reserve(line));
		return body;
	}

	// Pieces shared by the styles.

	/** "Hi Priya," for a named recipient, else "Hello {company} team,". */
	public static String greeting(OutreachFacts f) {
		return greeting(f.recipientFirstName(), f.company());
	}

	private static String greeting(String firstName, String company) {
		return firstName != null ? "Hi " + firstName + "," : "Hello " + company + " team,";
	}

	/**
	 * The email addressed to someone else: a first line that is one of Lumio's greetings ("Hi Priya," or "Hello
	 * {company} team,") is replaced with the greeting for {@code recipientName}. A greeting the candidate wrote
	 * themselves is left alone.
	 */
	public static String regreet(String content, String company, String recipientName) {
		if (content == null || content.isEmpty()) return content;
		int newline = content.indexOf('\n');
		String first = (newline < 0 ? content : content.substring(0, newline)).strip();
		boolean ours = first.equals(greeting(null, company)) || first.matches("Hi [\\p{L}][\\p{L}'’-]*,");
		if (!ours) return content;
		String wanted = greeting(OutreachFacts.firstName(recipientName), company);
		return wanted + (newline < 0 ? "" : content.substring(newline));
	}

	private static String signOff(OutreachFacts f) {
		return present(f.candidateName()) ? "Best regards,\n" + f.candidateName() : "Best regards";
	}

	private static String intro(OutreachFacts f) {
		String clause = degreeClause(f);
		if (present(f.candidateName())) return "I'm " + f.candidateName() + (clause.isEmpty() ? "." : ", " + clause + ".");
		return clause.isEmpty() ? "Thank you for taking the time to read this." : "I'm " + clause + ".";
	}

	/** "a B.Tech student in Computer Science at VIT, graduating in 2026", or "" without a degree. */
	static String degreeClause(OutreachFacts f) {
		if (!present(f.degree())) return "";
		boolean studying = f.graduationYear() != null && f.graduationYear() > f.currentYear();
		StringBuilder clause = new StringBuilder(article(f.degree())).append(' ').append(f.degree())
				.append(studying ? " student" : " graduate");
		if (present(f.fieldOfStudy())) clause.append(" in ").append(f.fieldOfStudy());
		if (present(f.institution())) clause.append(studying ? " at " : " from ").append(f.institution());
		if (f.graduationYear() != null) {
			clause.append(studying ? ", graduating in " + f.graduationYear() : " (class of " + f.graduationYear() + ")");
		}
		return clause.toString();
	}

	private static java.util.Optional<String> experience(OutreachFacts f) {
		String text = f.experienceText();
		if (text == null || f.experienceMonths() < 6) return java.util.Optional.empty();
		return java.util.Optional.of("I have " + text + " of experience"
				+ (f.employers().isEmpty() ? "" : ", including work at " + f.employers().get(0)) + ".");
	}

	/** The result that names one of the skills, else the first (measurable ones come first). */
	private static OutreachFacts.Win bestWin(OutreachFacts f, List<String> skills) {
		Predicate<OutreachFacts.Win> namesSkill = win -> skills.stream()
				.anyMatch(skill -> win.text().toLowerCase(Locale.ROOT).contains(skill.toLowerCase(Locale.ROOT)));
		return f.wins().stream().filter(namesSkill).findFirst().orElse(f.wins().isEmpty() ? null : f.wins().get(0));
	}

	/** "At Acme, I reduced …" when the result starts with a verb; otherwise the lead and the result as written. */
	private static String winSentence(OutreachFacts.Win win, String lead) {
		String text = sentence(win.text());
		String first = text.split("\\s+")[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z-]", "");
		if (VERBS.contains(first)) {
			String clause = "I " + lowerFirst(text);
			return win.workplace() && win.place() != null ? "At " + win.place() + ", " + clause : clause;
		}
		return lead.isEmpty() ? text : lead + lowerFirst(text);
	}

	private static String sentence(String text) {
		String clean = text.strip().replaceAll("\\s+", " ");
		return clean.matches(".*[.!?]$") ? clean : clean + ".";
	}

	private static String lowerFirst(String text) {
		if (text.isEmpty() || ACRONYM_START.matcher(text).find()) return text;
		return Character.toLowerCase(text.charAt(0)) + text.substring(1);
	}

	private static String article(String word) {
		char first = word.charAt(0);
		boolean vowel = "AEIOUaeiou".indexOf(first) >= 0;
		boolean letterName = "FHLMNRSX".indexOf(first) >= 0 && word.length() > 1
				&& (Character.isUpperCase(word.charAt(1)) || word.charAt(1) == '.');
		return vowel || letterName ? "an" : "a";
	}

	static String join(List<String> values) {
		if (values.isEmpty()) return "";
		if (values.size() == 1) return values.get(0);
		return String.join(", ", values.subList(0, values.size() - 1)) + " and " + values.get(values.size() - 1);
	}

	private static boolean present(String value) {
		return value != null && !value.isBlank();
	}

	/** A sentence and how readily it is dropped to fit the length: 0 never, higher first. */
	private record Line(String text, int weight) {
		static Line keep(String text) {
			return new Line(text, 0);
		}

		static Line drop(String text, int weight) {
			return new Line(text, weight);
		}
	}

	/** Greeting, paragraphs and sign-off, fitted to a word range by adding fillers or dropping optional lines. */
	private static final class Body {
		private final String greeting;
		private final String signOff;
		private final List<List<Line>> paragraphs = new ArrayList<>();
		private final List<Boolean> bulleted = new ArrayList<>();
		private final List<String> reserve = new ArrayList<>();
		private int fillAt = -1;

		Body(String greeting, String signOff) {
			this.greeting = greeting;
			this.signOff = signOff;
		}

		void paragraph(List<Line> lines) {
			if (lines.isEmpty()) return;
			paragraphs.add(new ArrayList<>(lines));
			bulleted.add(false);
		}

		void bullets(List<String> items) {
			if (items.isEmpty()) return;
			paragraphs.add(new ArrayList<>(items.stream().map(item -> Line.keep("- " + item)).toList()));
			bulleted.add(true);
		}

		/** Fillers go in a paragraph of their own at this point. */
		void fillHere() {
			paragraphs.add(new ArrayList<>());
			bulleted.add(false);
			fillAt = paragraphs.size() - 1;
		}

		/** A fact added to the last paragraph only if the email is too short. */
		void reserve(String line) {
			reserve.add(line);
		}

		void fit(int min, int max, List<String> fillers) {
			for (String line : reserve) {
				if (words() >= min) break;
				List<Line> last = paragraphs.get(paragraphs.size() - 1);
				last.add(last.size() - 1 < 0 ? 0 : last.size() - 1, Line.drop(line, 2));
			}
			for (String filler : fillers) {
				if (words() >= min || fillAt < 0) break;
				paragraphs.get(fillAt).add(Line.drop(filler, 9));
			}
			while (words() > max) {
				Line heaviest = null;
				List<Line> owner = null;
				for (List<Line> paragraph : paragraphs) {
					for (Line line : paragraph) {
						if (line.weight() > 0 && (heaviest == null || line.weight() >= heaviest.weight())) {
							heaviest = line;
							owner = paragraph;
						}
					}
				}
				if (heaviest == null) break;
				owner.remove(heaviest);
			}
		}

		int words() {
			return DraftText.words(render());
		}

		String render() {
			StringBuilder text = new StringBuilder(greeting);
			for (int i = 0; i < paragraphs.size(); i++) {
				List<Line> lines = paragraphs.get(i);
				if (lines.isEmpty()) continue;
				text.append("\n\n").append(String.join(bulleted.get(i) ? "\n" : " ",
						lines.stream().map(Line::text).toList()));
			}
			if (signOff != null) text.append("\n\n").append(signOff);
			return text.toString();
		}
	}
}
