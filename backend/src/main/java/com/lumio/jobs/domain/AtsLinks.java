package com.lumio.jobs.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds job boards named in a careers page's address or HTML (links, embeds, iframes and API calls), or in an address
 * from a web index: Greenhouse, Lever, Ashby, SmartRecruiters, Workable, Recruitee, Personio, Workday, Keka, Zoho
 * Recruit and Oracle Recruiting. A match is only a candidate: the board must still answer before it is offered as a source.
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
			new Finder(JobSourceType.ASHBY, "jobs\\.ashbyhq\\.com/([A-Za-z0-9._%-]+)"),
			new Finder(JobSourceType.SMARTRECRUITERS, "api\\.smartrecruiters\\.com/v1/companies/([A-Za-z0-9_-]+)"),
			new Finder(JobSourceType.SMARTRECRUITERS, "(?<![.\\w])(?:jobs|careers)\\.smartrecruiters\\.com/([A-Za-z0-9_-]+)"),
			new Finder(JobSourceType.WORKABLE, "apply\\.workable\\.com/api/v\\d+/(?:widget/)?accounts/([A-Za-z0-9_-]+)"),
			new Finder(JobSourceType.WORKABLE, "apply\\.workable\\.com/(?!api\\b|j\\b)([A-Za-z0-9_-]+)"),
			new Finder(JobSourceType.RECRUITEE, "(?<![.\\w-])([a-z0-9][a-z0-9-]{0,62})\\.recruitee\\.com"),
			new Finder(JobSourceType.PERSONIO, "(?<![.\\w-])([a-z0-9][a-z0-9-]{0,62})\\.jobs\\.personio\\.de"),
			new Finder(JobSourceType.PERSONIO, "(?<![.\\w-])([a-z0-9][a-z0-9-]{0,62}\\.jobs\\.personio\\.com)"),
			new Finder(JobSourceType.WORKDAY, "(?<![.\\w-])([a-z0-9-]+\\.wd\\d{1,3}\\.myworkdayjobs\\.com)/wday/cxs/[A-Za-z0-9_-]+/([A-Za-z0-9_-]+)"),
			new Finder(JobSourceType.WORKDAY, "(?<![.\\w-])([a-z0-9-]+\\.wd\\d{1,3}\\.myworkdayjobs\\.com)/(?:[a-z]{2}-[A-Za-z]{2}/)?(?!wday\\b)([A-Za-z0-9_-]+)"),
			new Finder(JobSourceType.KEKA, "(?<![.\\w-])([a-z0-9][a-z0-9-]{0,62})\\.keka\\.com/careers\\b"),
			new Finder(JobSourceType.ZOHO_RECRUIT, "(?<![.\\w-])([a-z0-9][a-z0-9-]{0,62}\\.zohorecruit\\.(?:in|com))/jobs/"),
			new Finder(JobSourceType.ORACLE, "(?<![.\\w-])([a-z0-9-]+\\.fa(?:\\.[a-z0-9]+)?\\.oraclecloud\\.com)/hcmUI/CandidateExperience/[A-Za-z-]+/sites/([A-Za-z0-9_-]+)"));

	/** Path parts and subdomains that are a provider's own pages, never a company's board. */
	private static final Set<String> NOT_BOARDS = Set.of("embed", "v1", "api", "static", "assets", "favicon.ico",
			"robots.txt", "sitemap.xml", "j", "www", "app", "apps", "help", "support", "docs", "blog", "login", "signin",
			"signup", "careers", "jobs", "cdn", "status", "developers", "wday", "oneclick-ui", "sr-jobs", "en-us");

	/** Demonstration and test portals, whose openings are made up. */
	private static final Pattern MADE_UP = Pattern.compile("[a-z0-9-]*demo\\d*|(?:sandbox|test|testing|staging|uat)\\d*");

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
				String lower = id.toLowerCase(Locale.ROOT);
				if (id.isEmpty() || NOT_BOARDS.contains(lower)) continue;
				boolean named = finder.provider() == JobSourceType.KEKA || finder.provider() == JobSourceType.ZOHO_RECRUIT;
				if (named && MADE_UP.matcher(lower.split("\\.", 2)[0]).matches()) continue;
				if (matcher.groupCount() > 1) {
					// Workday sites are often called Careers or Jobs; only Workday's own paths and locales are skipped.
					String site = matcher.group(2);
					if (finder.provider() == JobSourceType.WORKDAY && site.matches("(?i)wday|[a-z]{2}-[a-z]{2}|[a-z]{2}")) continue;
					id = lower + "/" + site;
				}
				else if (finder.lowerCase()) {
					id = lower;
				}
				found.add(new Board(finder.provider(), id));
			}
		}
		return new ArrayList<>(found);
	}

	/** The public page of a board, for operators and for a source's careers link. */
	public static String boardPage(JobSourceType provider, String boardId) {
		String id = boardId == null ? "" : boardId.strip();
		return switch (provider) {
			case GREENHOUSE -> "https://job-boards.greenhouse.io/" + id;
			case LEVER -> "https://jobs.lever.co/" + id;
			case ASHBY -> "https://jobs.ashbyhq.com/" + id;
			case SMARTRECRUITERS -> "https://careers.smartrecruiters.com/" + id;
			case WORKABLE -> "https://apply.workable.com/" + id + "/";
			case RECRUITEE -> "https://" + id + ".recruitee.com/";
			case PERSONIO -> id.contains(".") ? "https://" + id + "/" : "https://" + id + ".jobs.personio.de/";
			case WORKDAY -> "https://" + id;
			case KEKA -> "https://" + id + ".keka.com/careers";
			case ZOHO_RECRUIT -> "https://" + id + "/jobs/Careers";
			case ORACLE -> id.contains("/") ? "https://" + id.substring(0, id.indexOf('/')) + "/hcmUI/CandidateExperience/en/sites/"
					+ id.substring(id.indexOf('/') + 1) : null;
			default -> null;
		};
	}

	private record Finder(JobSourceType provider, Pattern pattern) {
		Finder(JobSourceType provider, String regex) {
			this(provider, Pattern.compile(regex, Pattern.CASE_INSENSITIVE));
		}

		/** Hosts are case-insensitive, so boards named by a subdomain are kept in lower case. */
		boolean lowerCase() {
			return switch (provider) {
				case RECRUITEE, PERSONIO, KEKA, ZOHO_RECRUIT -> true;
				default -> false;
			};
		}
	}
}
