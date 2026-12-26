package com.lumio.jobs.infrastructure;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.lumio.jobs.domain.JobSourceType;

/**
 * The website an employer gave for itself on its hosted job board: the link on its logo, its "Home Page" link or the
 * organisation's website in the page's own data. Platforms whose public page names none are left out.
 */
final class BoardWebsite {

	private static final Pattern LEVER = Pattern.compile("<a\\b[^>]*\\bhref=\"([^\"]+)\"[^>]*>[^<]{0,200}\\bHome Page\\s*</a>");
	private static final Pattern ASHBY = Pattern.compile("\"publicWebsite\":\"([^\"]+)\"");
	private static final Pattern ANCHOR = Pattern.compile("<a\\b[^>]*>");
	private static final Pattern LOGO = Pattern.compile("\\bclass=\"logo\"");
	private static final Pattern HREF = Pattern.compile("\\bhref=\"([^\"]+)\"");
	private static final Pattern ZOHO = Pattern.compile("(?:\"|&#34;|&quot;)org_info(?:\"|&#34;|&quot;):\\{.{0,2000}?"
			+ "(?:\"|&#34;|&quot;)website(?:\"|&#34;|&quot;):(?:\"|&#34;|&quot;)(.{4,300}?)(?:\"|&#34;|&quot;)", Pattern.DOTALL);

	private BoardWebsite() {
	}

	/** The public page of a board, or empty when its platform's page names no website. */
	static Optional<URI> page(JobSourceType provider, String boardId) {
		if (boardId == null || !boardId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,120}")) return Optional.empty();
		return switch (provider) {
			case LEVER -> Optional.of(URI.create("https://jobs.lever.co/" + boardId));
			case ASHBY -> Optional.of(URI.create("https://jobs.ashbyhq.com/" + boardId));
			case GREENHOUSE -> Optional.of(URI.create("https://job-boards.greenhouse.io/" + boardId));
			case ZOHO_RECRUIT -> boardId.matches("[a-z0-9-]+\\.zohorecruit\\.(in|com)")
					? Optional.of(URI.create("https://" + boardId + "/jobs/Careers")) : Optional.empty();
			default -> Optional.empty();
		};
	}

	static Optional<String> read(JobSourceType provider, String html) {
		String link = switch (provider) {
			case LEVER -> first(LEVER, html);
			case ASHBY -> first(ASHBY, html);
			case ZOHO_RECRUIT -> first(ZOHO, html);
			case GREENHOUSE -> logo(html);
			default -> null;
		};
		return clean(link);
	}

	private static String logo(String html) {
		Matcher anchor = ANCHOR.matcher(html);
		while (anchor.find()) {
			if (LOGO.matcher(anchor.group()).find()) return first(HREF, anchor.group());
		}
		return null;
	}

	/** The site's address without its path, so a campaign link on a logo still gives the site itself. */
	private static Optional<String> clean(String link) {
		if (link == null) return Optional.empty();
		String text = link.replace("&amp;", "&").replace("\\/", "/").replace("\\u002F", "/").strip();
		if (!text.contains("://")) text = "https://" + text;
		try {
			URI uri = URI.create(text.replace(" ", "%20"));
			boolean web = uri.getScheme() != null && List.of("http", "https").contains(uri.getScheme().toLowerCase(java.util.Locale.ROOT));
			if (!web || uri.getHost() == null || !uri.getHost().contains(".")) return Optional.empty();
			return Optional.of("https://" + uri.getHost().toLowerCase(java.util.Locale.ROOT));
		}
		catch (IllegalArgumentException exception) {
			return Optional.empty();
		}
	}

	private static String first(Pattern pattern, String html) {
		Matcher matcher = pattern.matcher(html);
		return matcher.find() ? matcher.group(1) : null;
	}
}
