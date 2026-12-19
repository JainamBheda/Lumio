package com.lumio.outreach.domain;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

/**
 * Writes a short follow-up to an application email that got no reply. It says when the candidate first wrote and about
 * which role; the first one adds a confirmed result, one the earlier email doesn't quote, if there is one, and the
 * second says it is the last. Nothing is claimed beyond {@link OutreachFacts}.
 */
public final class FollowUpTemplates {

	/** Lumio's candidates are in India, so dates read as they would there. */
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)
			.withZone(ZoneId.of("Asia/Kolkata"));

	/**
	 * @param subject the subject of the first email, kept so mail apps show both in one conversation
	 * @param earlier the text of the first email as it was sent
	 * @param number 1 for the first follow-up, 2 for the second
	 */
	public DraftText write(OutreachFacts facts, String subject, String earlier, Instant firstSentAt, int number) {
		String role = "the " + facts.jobTitle() + " role at " + facts.company();
		StringBuilder text = new StringBuilder(StyledTemplates.greeting(facts)).append("\n\n");
		if (number <= 1) {
			text.append("I wrote to you on ").append(DAY.format(firstSentAt)).append(" about ").append(role)
					.append(", and I'm still very interested.");
			unmentioned(facts, earlier).ifPresent(win -> text.append("\n\n")
					.append(StyledTemplates.winSentence(win, "One result I'm proud of: ")));
			text.append("\n\nIs the role still open? I'd be glad to share anything else you need.");
		}
		else {
			text.append("I'm checking in once more about ").append(role).append(", which I first wrote about on ")
					.append(DAY.format(firstSentAt)).append(".")
					.append("\n\nIf it has been filled, or I'm not the right fit, a one-line reply would be a real help. "
							+ "I won't write about it again.");
		}
		return new DraftText(replySubject(subject), text.append("\n\n").append(StyledTemplates.signOff(facts)).toString());
	}

	/** "Re: …", once. */
	static String replySubject(String subject) {
		String clean = subject == null ? "" : subject.strip();
		return clean.toLowerCase(Locale.ROOT).startsWith("re:") ? clean : "Re: " + clean;
	}

	/** The first confirmed result the earlier email doesn't contain. */
	private static Optional<OutreachFacts.Win> unmentioned(OutreachFacts facts, String earlier) {
		String said = plain(earlier);
		return facts.wins().stream().filter(win -> !said.contains(plain(win.text()))).findFirst();
	}

	private static String plain(String text) {
		return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").replaceAll("[.!?]+$", "").strip();
	}
}
