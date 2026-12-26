package com.lumio.outreach.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.lumio.common.skills.SkillCatalog;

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
			"Thank you for reading, and for considering my application.");
	private static final Set<String> VERBS = Set.of("built", "led", "won", "made", "ran", "wrote", "cut", "grew", "set",
			"drove", "shipped", "designed", "developed", "created", "implemented", "launched", "reduced", "increased",
			"improved", "automated", "migrated", "delivered", "optimised", "optimized", "mentored", "managed", "analysed",
			"analyzed", "trained", "deployed", "published", "organised", "organized", "redesigned", "rebuilt", "added",
			"tested", "scaled", "secured", "raised", "saved", "cleaned", "modelled", "modeled", "contributed",
			"co-founded", "founded", "presented", "taught", "researched", "integrated", "refactored", "streamlined", "closed",
			"moved", "brought", "worked", "collaborated", "assisted", "maintained", "conducted", "performed", "supported",
			"prepared", "resolved", "debugged", "configured", "monitored", "engineered", "achieved", "enhanced", "used",
			"participated", "established", "executed", "studied", "gained", "handled", "coordinated", "ported", "documented", "audited", "negotiated", "onboarded");
	/** Words in "ed" that usually describe what follows: "Distributed cache for ...". */
	private static final Set<String> NOT_VERBS = Set.of("distributed", "embedded", "advanced", "detailed", "skilled",
			"experienced", "certified", "dedicated", "motivated", "unified", "centralised", "centralized", "personalised",
			"personalized", "customised", "customized", "simplified", "need", "speed", "feed", "cloud-based", "web-based",
			"ai-based", "ai-powered", "event-based", "role-based", "java-based", "python-based", "featured", "combined",
			"hosted", "shared", "limited", "related", "proposed", "supervised", "unsupervised");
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

	/** Opens with a need of the listing and a result that answers it, then more proof, the fit, and background. */
	private static Body gapProof(OutreachFacts f) {
		Body body = new Body(greeting(f), signOff(f));
		List<String> need = f.matchedSkills().stream().limit(2).toList();
		List<OutreachFacts.Win> evidence = evidence(f, need, 3);
		List<Line> opening = new ArrayList<>();
		if (need.isEmpty()) opening.add(Line.keep("I'm writing about the " + f.jobTitle() + " role at " + f.company() + "."));
		else opening.add(Line.keep("Your " + f.jobTitle() + " listing asks for " + join(need) + "."));
		if (!evidence.isEmpty()) opening.add(Line.keep(told(f, evidence.get(0), "Here is one example: ")));
		else if (!need.isEmpty()) {
			opening.add(Line.keep("I work with " + join(need) + (f.projects().isEmpty() ? "."
					: ", and I'd be glad to talk you through my project " + f.projects().get(0) + ".")));
		}
		body.paragraph(opening);

		List<Line> why = new ArrayList<>();
		if (evidence.size() > 1) {
			why.add(Line.drop("Here is more of what I'd bring.", 6));
			why.addAll(story(f, evidence, "").subList(1, evidence.size()));
		}
		used(f, f.matchedSkills()).ifPresent(line -> why.add(Line.drop(line, 3)));
		body.paragraph(why);
		body.paragraph(fit(f, true));

		List<Line> background = new ArrayList<>();
		background.add(Line.keep(intro(f)));
		background(f).ifPresent(line -> background.add(Line.drop(line, 2)));
		List<String> others = f.skills().stream().filter(skill -> !need.contains(skill)).limit(4).toList();
		if (!others.isEmpty()) background.add(Line.drop((need.isEmpty() ? "I work with " : "I also work with ") + join(others) + ".", 5));
		body.paragraph(background);
		body.fillHere();
		body.paragraph(List.of(Line.keep("I'd welcome a short conversation about how I could help the " + f.company()
				+ " team with this work.")));
		return body;
	}

	/** Who and which role, then why to hire them, the skills that fit and where they were used, and why the role fits. */
	private static Body straightPitch(OutreachFacts f) {
		Body body = new Body(greeting(f), signOff(f));
		List<Line> who = new ArrayList<>(List.of(Line.keep("I'm writing to apply for the " + f.jobTitle() + " role at "
				+ f.company() + "."), Line.keep(intro(f))));
		background(f).ifPresent(line -> who.add(Line.drop(line, 2)));
		body.paragraph(who);

		List<OutreachFacts.Win> evidence = evidence(f, f.matchedSkills(), 3);
		List<Line> why = story(f, evidence, "One result I'm proud of: ");
		if (!why.isEmpty()) why.add(0, Line.drop("Here is why I think I'd do this job well.", 6));
		body.paragraph(why);

		body.paragraph(skills(f, 4, 3));
		body.paragraph(fit(f, true));
		body.fillHere();
		body.paragraph(List.of(Line.keep("I'd value the chance to talk about the role and what you need from the person in it.")));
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
		List<OutreachFacts.Win> evidence = evidence(f, f.matchedSkills(), 3);
		List<Line> story = story(f, evidence, "The closest thing I've done: ");
		if (evidence.isEmpty() && !f.projects().isEmpty()) {
			story.add(Line.keep("The closest thing I've worked on is my project " + f.projects().get(0) + "."));
		}
		body.paragraph(story);
		body.paragraph(fit(f, false));
		List<Line> background = new ArrayList<>();
		background.add(Line.keep(intro(f)));
		background(f).ifPresent(line -> background.add(Line.drop(line, 2)));
		background.addAll(skills(f, 4, 3));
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
		if (bullets.size() < 3) {
			evidence(f, f.matchedSkills(), 6).stream().filter(done -> !f.wins().contains(done)).limit(3 - bullets.size())
					.forEach(done -> bullets.add(sentence(done.text())));
		}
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
		if (!f.matchedSkills().isEmpty()) body.paragraph(skills(f, 4, 3));
		body.paragraph(fit(f, true));
		List<Line> close = new ArrayList<>();
		background(f).ifPresent(line -> close.add(Line.drop(line, 2)));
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
		OutreachFacts.Win best = evidence(f, f.matchedSkills().stream().limit(2).toList(), 1).stream().findFirst().orElse(null);
		if (best != null) lines.add(Line.drop(told(f, best, ""), 2));
		else background(f).ifPresent(line -> lines.add(Line.drop(line, 2)));
		lines.addAll(skills(f, 3, 3));
		lines.add(Line.keep("Could we find a few minutes to talk about the role?"));
		body.paragraph(lines);
		if (best != null) background(f).ifPresent(line -> body.reserve(line));
		return body;
	}

	/**
	 * Why the role suits the candidate: a line of the listing's own duties and what they already have for it (or, without
	 * one, what the listing says about the team), and that it is a role they are looking for.
	 */
	private static List<Line> fit(OutreachFacts f, boolean mayQuoteTheTeam) {
		List<Line> lines = new ArrayList<>();
		if (!f.duties().isEmpty()) {
			String duty = f.duties().get(0);
			Set<String> named = new HashSet<>();
			SkillCatalog.find(duty).forEach(skill -> named.add(key(skill)));
			List<String> mine = f.skills().stream().filter(skill -> named.contains(key(skill))).limit(3).toList();
			lines.add(Line.drop("One part of the job in your listing is \"" + duty + "\". " + (mine.isEmpty()
					? "That's work I'd be glad to take on."
					: "I already work with " + join(mine) + ", so I could be useful there early on."), 1));
		}
		else if (mayQuoteTheTeam && f.observation() != null) {
			lines.add(Line.drop("Your listing also says: \"" + f.observation() + "\" That's a team I'd like to work with.", 1));
		}
		if (f.wanted()) lines.add(Line.drop(lines.isEmpty()
				? "This is the kind of role I'm looking for right now." : "It's also the kind of role I'm looking for right now.", 6));
		return lines;
	}

	/** The skills the listing asks for and where the candidate used them, or their main skills when it asks for none. */
	private static List<Line> skills(OutreachFacts f, int limit, int weight) {
		List<String> asked = f.matchedSkills().stream().limit(limit).toList();
		if (asked.isEmpty()) {
			List<String> main = f.skills().stream().limit(limit).toList();
			return main.isEmpty() ? List.of() : List.of(Line.drop("I work with " + join(main) + ".", weight));
		}
		String ask = "Your listing asks for " + join(asked);
		for (OutreachFacts.Place place : f.places()) {
			if (shared(place, asked).size() == asked.size()) {
				return List.of(Line.drop(ask + ", which I've used" + where(place) + ".", weight));
			}
		}
		Line working = Line.drop(ask + ", and I work with " + (asked.size() == 1 ? "it" : asked.size() == 2 ? "both" : "all of them")
				+ ".", weight);
		return used(f, asked).map(line -> List.of(working, Line.drop(line, weight + 1))).orElse(List.of(working));
	}

	/** Up to three things the candidate did, told one after another without naming the same employer again. */
	private static List<Line> story(OutreachFacts f, List<OutreachFacts.Win> evidence, String lead) {
		List<Line> lines = new ArrayList<>();
		String at = null;
		for (int i = 0; i < evidence.size(); i++) {
			OutreachFacts.Win win = evidence.get(i);
			boolean sameJob = win.workplace() && win.place() != null && win.place().equals(at);
			String text = sameJob && startsWithVerb(sentence(win.text())) ? "I also " + lowerFirst(sentence(win.text()))
					: told(f, win, i == 0 ? lead : i == 1 ? "Another: " : "And one more: ");
			lines.add(i == 0 ? Line.keep(text) : Line.drop(text, i == 1 ? 4 : 7));
			at = win.workplace() ? win.place() : null;
		}
		return lines;
	}

	private static List<String> shared(OutreachFacts.Place place, List<String> skills) {
		Set<String> there = new HashSet<>();
		place.skills().forEach(skill -> there.add(key(skill)));
		return skills.stream().filter(skill -> there.contains(key(skill))).toList();
	}

	private static String where(OutreachFacts.Place place) {
		return (place.workplace() ? " at " : " in my project ") + place.name();
	}

	/** "I've used Java and Spring Boot at Infosys, and React in my project PlaceMe.", from the skills named for each. */
	static Optional<String> used(OutreachFacts f, List<String> skills) {
		List<String> left = new ArrayList<>(skills);
		List<String> parts = new ArrayList<>();
		while (parts.size() < 2 && !left.isEmpty()) {
			OutreachFacts.Place best = null;
			List<String> most = List.of();
			for (OutreachFacts.Place place : f.places()) {
				List<String> shared = shared(place, left);
				if (shared.size() > most.size()) {
					best = place;
					most = shared;
				}
			}
			if (best == null) break;
			parts.add(join(most.stream().limit(4).toList()) + where(best));
			left.removeAll(most);
		}
		return parts.isEmpty() ? Optional.empty() : Optional.of("I've used " + String.join(", and ", parts) + ".");
	}

	/** Experience with the latest role held, "I've worked as a QA Intern at Acme." when it is under six months. */
	private static Optional<String> background(OutreachFacts f) {
		String text = f.experienceMonths() != null && f.experienceMonths() >= 6 ? f.experienceText() : null;
		OutreachFacts.Place job = f.places().stream().filter(place -> place.workplace() && present(place.role())).findFirst()
				.orElse(null);
		if (job == null) return experience(f);
		String held = article(job.role()) + " " + job.role() + " at " + job.name() + ".";
		return Optional.of(text == null ? "I've worked as " + held : "I have " + text + " of experience, including work as " + held);
	}

	/**
	 * What the candidate has done, the best evidence for {@code skills} first: their results, then what they wrote about
	 * their jobs and projects. A line counts for a skill when it names it or the job or project used it.
	 */
	static List<OutreachFacts.Win> evidence(OutreachFacts f, List<String> skills, int limit) {
		List<OutreachFacts.Win> all = new ArrayList<>(f.wins());
		int results = all.size();
		for (OutreachFacts.Place place : f.places()) {
			place.lines().stream().filter(line -> DraftText.words(line) >= 5 && DraftText.words(line) <= 40)
					.forEach(line -> all.add(new OutreachFacts.Win(line, place.name(), place.workplace(), List.of())));
		}
		record Ranked(OutreachFacts.Win win, int score) { }
		List<Ranked> ranked = new ArrayList<>();
		for (int i = 0; i < all.size(); i++) {
			OutreachFacts.Win win = all.get(i);
			String text = win.text().toLowerCase(Locale.ROOT);
			boolean names = skills.stream().anyMatch(skill -> text.contains(skill.toLowerCase(Locale.ROOT)));
			ranked.add(new Ranked(win, (i < results ? 2 : 0) + (names ? 1 : 0)));
		}
		return ranked.stream().sorted(Comparator.comparingInt((Ranked r) -> -r.score())).map(Ranked::win).limit(limit).toList();
	}

	/** {@link #winSentence} with the project it belongs to, or a lead that fits a line that doesn't start with a verb. */
	static String told(OutreachFacts f, OutreachFacts.Win win, String lead) {
		String text = sentence(win.text());
		String place = win.place();
		boolean project = place != null && !win.workplace() && f.projects().stream().anyMatch(place::equalsIgnoreCase);
		boolean named = place != null && Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(place)
				+ "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE).matcher(text).find();
		if (startsWithVerb(text)) return project && !named ? "In my project " + place + ", I " + lowerFirst(text) : winSentence(win, lead);
		if (win.workplace() && place != null) {
			return firstWord(text).endsWith("ing") ? "At " + place + ", my work included " + lowerFirst(text)
					: "From my work at " + place + ": " + lowerFirst(text);
		}
		return project && !named ? "One project I'd point to is " + place + ": " + lowerFirst(text) : winSentence(win, lead);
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

	static String signOff(OutreachFacts f) {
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

	static Optional<String> experience(OutreachFacts f) {
		String text = f.experienceText();
		if (text == null || f.experienceMonths() < 6) return Optional.empty();
		return Optional.of("I have " + text + " of experience"
				+ (f.employers().isEmpty() ? "" : ", including work at " + f.employers().get(0)) + ".");
	}

	/** "At Acme, I reduced …" when the result starts with a verb; otherwise the lead and the result as written. */
	static String winSentence(OutreachFacts.Win win, String lead) {
		String text = sentence(win.text());
		if (startsWithVerb(text)) {
			String clause = "I " + lowerFirst(text);
			return win.workplace() && win.place() != null ? "At " + win.place() + ", " + clause : clause;
		}
		return lead.isEmpty() ? text : lead + lowerFirst(text);
	}

	private static boolean startsWithVerb(String text) {
		String first = firstWord(text);
		return VERBS.contains(first) || (first.length() > 4 && first.endsWith("ed") && !NOT_VERBS.contains(first));
	}

	private static String firstWord(String text) {
		return text.split("\\s+")[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z-]", "");
	}

	private static String key(String skill) {
		return SkillCatalog.canonical(skill.strip()).toLowerCase(Locale.ROOT);
	}

	private static String sentence(String text) {
		String clean = text.strip().replaceAll("\\s+", " ");
		return clean.matches(".*[.!?]$") ? clean : clean + ".";
	}

	private static String lowerFirst(String text) {
		if (text.isEmpty() || ACRONYM_START.matcher(text).find()) return text;
		// "Java services" keeps its capital: the line starts with a name.
		if (!SkillCatalog.find(text.split("[\\s,]+")[0]).isEmpty()) return text;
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
