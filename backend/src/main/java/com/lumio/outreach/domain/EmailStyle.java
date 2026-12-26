package com.lumio.outreach.domain;

import java.util.Locale;
import java.util.Optional;

/** How an application email is written. Names and descriptions are Lumio's own. */
public enum EmailStyle {

	GAP_PROOF("Gap & proof", 140, 260, """
			Open by naming one need the job listing states, in the listing's own terms, using only skills the candidate \
			has, and answer it with one result from WINS that shows they can meet it. Next, why they are worth hiring: a \
			second piece of evidence from WINS or JOBS AND PROJECTS, and where they used the skills the listing asks for. \
			Then why the role fits them: connect one line of LISTING_DUTIES to what they have done. Then one or two \
			sentences on background, and a short ask for a conversation."""),
	STRAIGHT_PITCH("Straight pitch", 140, 260, """
			Say plainly which role this is for and who the candidate is (degree, experience). Next, why they are worth \
			hiring: the two strongest pieces of evidence from WINS or JOBS AND PROJECTS, each tied to something the role \
			needs. Then the skills that fit the listing and where they were used, why the role fits the candidate \
			(connect one line of LISTING_DUTIES to what they have done), and a short ask."""),
	FIELD_NOTE("Field note", 140, 260, """
			Open with something LISTING_EXCERPT says about the employer or the team, quoted exactly in double quotes. \
			Connect it to a result or project from WINS or JOBS AND PROJECTS and say what the candidate did there. Then \
			why they would be useful on this work: one line of LISTING_DUTIES and the skills they already have for it. \
			Then background and a short ask."""),
	THREE_WINS("Three wins", 140, 260, """
			One or two opening sentences, then exactly three lines that start with "- ", each one result from WINS (use \
			a line from JOBS AND PROJECTS, a project or a skill when there are fewer than three results). Then a short \
			paragraph on why these matter for this role, using the skills it asks for and one line of LISTING_DUTIES, and \
			a closing sentence with a short ask."""),
	FOUR_LINES("Four lines", 60, 110, """
			Four or five sentences after the greeting: the role and who the candidate is, the single strongest result \
			from WINS, which skills the listing asks for they have used and where, and a short ask. Nothing else.""");

	private final String label;
	private final int minWords;
	private final int maxWords;
	private final String instructions;

	EmailStyle(String label, int minWords, int maxWords, String instructions) {
		this.label = label;
		this.minWords = minWords;
		this.maxWords = maxWords;
		this.instructions = instructions;
	}

	public String label() {
		return label;
	}

	/** Words in the body, greeting and sign-off included. */
	public int minWords() {
		return minWords;
	}

	public int maxWords() {
		return maxWords;
	}

	/** What the model is told about this style. */
	public String instructions() {
		return instructions;
	}

	public static Optional<EmailStyle> parse(String value) {
		if (value == null || value.isBlank()) return Optional.empty();
		try {
			return Optional.of(valueOf(value.strip().toUpperCase(Locale.ROOT)));
		}
		catch (IllegalArgumentException unknown) {
			return Optional.empty();
		}
	}
}
