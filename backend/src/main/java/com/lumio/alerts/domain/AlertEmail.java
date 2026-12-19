package com.lumio.alerts.domain;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The alert email, as plain text and as HTML with the same words. No pictures and no tracked links: each link goes
 * straight to the page it names.
 */
public record AlertEmail(String subject, String text, String html) {

	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
			.withZone(AlertSchedule.ZONE);
	private static final int SKILLS = 5;
	private static final int SUBJECT = 120;
	private static final Map<String, String> WORDS = Map.of("ONSITE", "On-site", "HYBRID", "Hybrid", "REMOTE", "Remote",
			"FULL_TIME", "Full-time", "PART_TIME", "Part-time", "INTERNSHIP", "Internship", "CONTRACT", "Contract");
	private static final String TITLE = "New jobs that match your profile";
	private static final String ADVICE = "Read the listing on the employer's page before you apply. "
			+ "Real employers don't ask you to pay for a job.";
	private static final String PROMISE = "It has no tracking pixels or tracked links.";

	/**
	 * One listing. {@code strong} is a Strong match, otherwise it is a Good one. {@code credit} names a job feed that must
	 * be credited with a link to {@code sourceUrl}; null for listings from the employer's own board.
	 */
	public record Listing(UUID id, String title, String company, String location, String workMode, String employmentType,
			Instant postedAt, boolean strong, List<String> has, List<String> missing, String credit, String sourceUrl) { }

	/** {@code more} counts the other new matches, which are on the site. */
	public static AlertEmail of(String appUrl, String stopToken, AlertSchedule.Frequency frequency, List<Listing> listings,
			int more) {
		String settings = appUrl + "/settings#job-alerts";
		String stop = appUrl + "/job-alerts/stop?t=" + stopToken;
		String why = "You get this email because you turned on "
				+ (frequency == AlertSchedule.Frequency.WEEKLY ? "weekly" : "daily") + " job alerts in Pentalamp.";
		StringBuilder text = new StringBuilder(TITLE).append(", best match first.\n\n");
		StringBuilder html = new StringBuilder("""
				<!DOCTYPE html><html lang="en"><body style="margin:0;background:#ffffff;color:#111111;\
				font-family:Arial,Helvetica,sans-serif;font-size:15px;line-height:1.5">\
				<div style="max-width:600px;margin:0 auto;padding:24px">\
				<p style="margin:0 0 4px;font-weight:bold">Pentalamp</p>\
				<h1 style="margin:0 0 20px;font-size:20px;line-height:1.3">%s</h1>""".formatted(TITLE));
		for (Listing job : listings) {
			String title = clean(job.title());
			String company = clean(job.company());
			String link = appUrl + "/jobs/" + job.id();
			String facts = facts(job);
			String fit = fit(job);
			text.append(title).append(" at ").append(company).append('\n');
			if (!facts.isEmpty()) text.append(facts).append('\n');
			text.append(fit).append('\n').append(link).append('\n');
			html.append("<div style=\"margin:0 0 16px;padding:0 0 16px;border-bottom:1px solid #dddddd\">")
					.append(link(link, title, "color:#111111;font-size:16px;font-weight:bold"))
					.append("<div>").append(escape(company)).append("</div>");
			if (!facts.isEmpty()) html.append("<div style=\"color:#555555\">").append(escape(facts)).append("</div>");
			html.append("<div>").append(escape(fit)).append("</div>");
			if (job.credit() != null && web(job.sourceUrl())) {
				text.append(job.credit()).append(": ").append(job.sourceUrl()).append('\n');
				html.append("<div>").append(link(job.sourceUrl(), job.credit(), "color:#555555")).append("</div>");
			}
			text.append('\n');
			html.append("</div>");
		}
		if (more > 0) {
			String rest = more == 1 ? "1 more new match is on Pentalamp" : more + " more new matches are on Pentalamp";
			text.append(rest).append(": ").append(appUrl).append("/jobs\n\n");
			html.append("<p>").append(link(appUrl + "/jobs", rest, "color:#111111;font-weight:bold")).append("</p>");
		}
		text.append(ADVICE).append("\n\n-- \n").append(why).append(' ').append(PROMISE)
				.append("\nChange how often: ").append(settings).append("\nStop these emails: ").append(stop).append('\n');
		html.append("<p>").append(escape(ADVICE)).append("</p><p style=\"margin:24px 0 0;color:#555555;font-size:13px\">")
				.append(escape(why)).append(' ').append(escape(PROMISE)).append("<br>")
				.append(link(settings, "Change how often", "color:#555555")).append(" or ")
				.append(link(stop, "stop these emails", "color:#555555")).append(".</p></div></body></html>");
		return new AlertEmail(subject(listings, more), text.toString(), html.toString());
	}

	private static String subject(List<Listing> listings, int more) {
		int count = listings.size() + more;
		if (count > 1) return count + " new jobs match your profile";
		String subject = "New match: " + clean(listings.get(0).title()) + " at " + clean(listings.get(0).company());
		return subject.length() <= SUBJECT ? subject : subject.substring(0, SUBJECT - 1).strip() + "…";
	}

	private static String facts(Listing job) {
		return Stream.of(clean(job.location()), word(job.workMode()), word(job.employmentType()),
						job.postedAt() == null ? null : "Posted " + DAY.format(job.postedAt()))
				.filter(value -> value != null && !value.isBlank()).collect(Collectors.joining(" · "));
	}

	private static String word(String code) {
		return code == null ? null : WORDS.get(code);
	}

	private static String fit(Listing job) {
		String fit = job.strong() ? "Strong match." : "Good match.";
		if (!job.has().isEmpty()) fit += " You have " + skills(job.has()) + ".";
		if (!job.missing().isEmpty()) fit += " It also asks for " + skills(job.missing()) + ".";
		return fit;
	}

	private static String skills(List<String> names) {
		String shown = names.stream().limit(SKILLS).map(AlertEmail::clean).collect(Collectors.joining(", "));
		return names.size() > SKILLS ? shown + " and more" : shown;
	}

	private static boolean web(String url) {
		return url != null && (url.startsWith("https://") || url.startsWith("http://"))
				&& url.chars().noneMatch(character -> Character.isWhitespace(character) || Character.isISOControl(character));
	}

	/** Listing text is written by employers: one line, without control or invisible characters. */
	private static String clean(String value) {
		return value == null ? null : value.replaceAll("[\\p{Cntrl}\\p{Cf}\\s]+", " ").strip();
	}

	private static String link(String url, String words, String style) {
		return "<a href=\"" + escape(url) + "\" style=\"" + style + "\">" + escape(words) + "</a>";
	}

	private static String escape(String value) {
		return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
				.replace("'", "&#39;");
	}
}
