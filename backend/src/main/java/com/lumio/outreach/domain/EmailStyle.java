package com.lumio.outreach.domain;

import java.util.Locale;
import java.util.Optional;

/** How an application email is written. Names and descriptions are Lumio's own. */
public enum EmailStyle {

	GAP_PROOF("Gap & proof", 120, 180, """
			Open by naming one need the job listing states, in the listing's own terms, using only skills the candidate \
			has. Answer it with one result from WINS that shows the candidate can meet it. Then one or two sentences on \
			background and other skills, and a short ask for a conversation."""),
	STRAIGHT_PITCH("Straight pitch", 120, 180, """
			Say plainly which role this is for and who the candidate is (degree, experience). Give the one or two \
			strongest results from WINS, the candidate's skills that fit the listing, and a short ask."""),
	FIELD_NOTE("Field note", 120, 180, """
			Open with something LISTING_EXCERPT says about the employer or the team, quoted exactly in double quotes. \
			Connect it to one result or project from WINS. Then background and a short ask."""),
	THREE_WINS("Three wins", 120, 180, """
			One opening sentence, then exactly three lines that start with "- ", each one result from WINS (use a \
			project or a skill when there are fewer than three results), then one closing sentence with a short ask."""),
	FOUR_LINES("Four lines", 50, 90, """
			Three or four sentences after the greeting: the role, who the candidate is, the single strongest result \
			from WINS, and a short ask. Nothing else.""");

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
