package com.lumio.jobs.domain;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One job on Greenhouse, Lever or Ashby, read from the address of its listing, application form or confirmation page.
 * The board and id are the ones the same listing is stored with when Lumio syncs that board. {@code page} is the
 * listing's plain address, without tracking parameters.
 */
public record AtsJobLink(JobSourceType provider, String boardId, String externalId, String page) {

	private static final Pattern GREENHOUSE_HOST = Pattern.compile("(?:job-)?boards(\\.eu)?\\.greenhouse\\.io");
	private static final Pattern GREENHOUSE_JOB = Pattern.compile("/([A-Za-z0-9_-]{1,120})/jobs/(\\d{1,20})(?:/.*)?");
	private static final Pattern LEVER_HOST = Pattern.compile("jobs(?:\\.eu)?\\.lever\\.co");
	private static final Pattern BOARD_AND_UUID = Pattern.compile(
			"/([^/]{1,180})/([0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})(?:/.*)?");

	/** Empty for any other address. */
	public static Optional<AtsJobLink> parse(String address) {
		if (address == null || address.length() > 2000) return Optional.empty();
		URI uri;
		try {
			uri = new URI(address.strip());
		}
		catch (URISyntaxException invalid) {
			return Optional.empty();
		}
		if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawPath() == null
				|| uri.getUserInfo() != null || uri.getPort() != -1) {
			return Optional.empty();
		}
		String host = uri.getHost().toLowerCase(Locale.ROOT);
		Matcher greenhouse = GREENHOUSE_HOST.matcher(host);
		if (greenhouse.matches()) return greenhouse(uri, greenhouse.group(1) == null ? "" : ".eu");
		JobSourceType provider = LEVER_HOST.matcher(host).matches() ? JobSourceType.LEVER
				: host.equals("jobs.ashbyhq.com") ? JobSourceType.ASHBY : null;
		Matcher job = BOARD_AND_UUID.matcher(uri.getRawPath());
		if (provider == null || !job.matches()) return Optional.empty();
		String id = job.group(2).toLowerCase(Locale.ROOT);
		return Optional.of(new AtsJobLink(provider, URLDecoder.decode(job.group(1), StandardCharsets.UTF_8), id,
				"https://" + host + "/" + job.group(1) + "/" + id));
	}

	private static Optional<AtsJobLink> greenhouse(URI uri, String region) {
		Matcher job = GREENHOUSE_JOB.matcher(uri.getRawPath());
		String board = null;
		String id = null;
		if (job.matches()) {
			board = job.group(1);
			id = job.group(2);
		}
		else if (uri.getRawPath().startsWith("/embed/job_app")) {
			board = parameter(uri, "for");
			id = parameter(uri, "token");
		}
		if (board == null || id == null || !board.matches("[A-Za-z0-9_-]{1,120}") || !id.matches("\\d{1,20}")) {
			return Optional.empty();
		}
		return Optional.of(new AtsJobLink(JobSourceType.GREENHOUSE, board, id,
				"https://job-boards" + region + ".greenhouse.io/" + board + "/jobs/" + id));
	}

	private static String parameter(URI uri, String name) {
		if (uri.getRawQuery() == null) return null;
		for (String pair : uri.getRawQuery().split("&")) {
			if (pair.startsWith(name + "=")) return pair.substring(name.length() + 1);
		}
		return null;
	}

	/** The same job, whatever the address looked like. Board names differ only in case between a link and a source. */
	public boolean sameJob(AtsJobLink other) {
		return provider == other.provider && boardId.equalsIgnoreCase(other.boardId) && externalId.equals(other.externalId);
	}
}
