package com.lumio.jobs.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds Greenhouse, Lever and Ashby job boards named in a careers page's address
 * or HTML (links, embeds, iframes and API calls). A match is only a candidate:
 * the board must still answer before it is offered as a source.
 */
public final class AtsLinks {

	public record Board(JobSourceType provider, String boardId) { }

	private static final List<Finder> FINDERS = List.of(
			new Finder(JobSourceType.GREENHOUSE, "(?:boards|job-boards)(?:\\.eu)?\\.greenhouse\\.io/embed/job_board(?:/js)?\\?(?:[^\"'\\s<>]*&(?:amp;)?)?for=([A-Za-z0-9_-]+)"),
			new Finder(JobSourceType.GREENHOUSE, "boards-api(?:\\.eu)?\\.greenhouse\\.io/v1/boards/([A-Za-z0-9_-]+)"),
			new Finder(JobSourceType.GREENHOUSE, "(?:boards|job-boards)(?:\\.eu)?\\.greenhouse\\.io/(?!embed\\b|v1\\b)([A-Za-z0-9_-]+)"),
			new Finder(JobSourceType.LEVER, "api\\.lever\\.co/v0/postings/([A-Za-z0-9._-]+)"),
			// jobs.eu.lever.co is Lever's EU service, which the Lever adapter does not read.
			new Finder(JobSourceType.LEVER, "(?<![.\\w])jobs\\.lever\\.co/([A-Za-z0-9._-]+)"),
			new Finder(JobSourceType.ASHBY, "api\\.ashbyhq\\.com/posting-api/job-board/([A-Za-z0-9._%-]+)"),
			new Finder(JobSourceType.ASHBY, "jobs\\.ashbyhq\\.com/([A-Za-z0-9._%-]+)"));

	private static final Set<String> NOT_BOARDS = Set.of("embed", "v1", "api", "static", "assets", "favicon.ico",
			"robots.txt", "sitemap.xml");

	private AtsLinks() {
	}

	/** Distinct boards in the order they first appear. */
	public static List<Board> find(String text) {
		Set<Board> found = new LinkedHashSet<>();
		if (text == null) return List.of();
		for (Finder finder : FINDERS) {
			Matcher matcher = finder.pattern().matcher(text);
			while (matcher.find()) {
				String id = java.net.URLDecoder.decode(matcher.group(1), java.nio.charset.StandardCharsets.UTF_8)
						.replaceAll("[._-]+$", "");
				if (!id.isEmpty() && !NOT_BOARDS.contains(id.toLowerCase(Locale.ROOT))) found.add(new Board(finder.provider(), id));
			}
		}
		return new ArrayList<>(found);
	}

	private record Finder(JobSourceType provider, Pattern pattern) {
		Finder(JobSourceType provider, String regex) {
			this(provider, Pattern.compile(regex, Pattern.CASE_INSENSITIVE));
		}
	}
}
