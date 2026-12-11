package com.lumio.jobs.infrastructure;

import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Reads an employer's icon from its own site: the icons its home page declares (apple-touch-icon first, then the
 * largest icon), then {@code /favicon.ico}. Every request, redirects included, must stay on the employer's domain and
 * follows robots.txt. Only PNG, JPEG, GIF, WebP and ICO files up to 256 KB are kept, recognised by their bytes; SVG,
 * which can carry script, is never read.
 */
@Component
public class CompanyLogoReader {

	public static final int MAX_BYTES = 256 * 1024;
	private static final int MAX_TRIES = 3;
	private static final Pattern LINK = Pattern.compile("<link\\b[^>]*>", Pattern.CASE_INSENSITIVE);

	private final WebPageFetcher fetcher;

	public CompanyLogoReader(WebPageFetcher fetcher) {
		this.fetcher = fetcher;
	}

	/** A logo ready to store: its type (from the bytes), the bytes, their SHA-256 and where they came from. */
	public record Logo(String contentType, byte[] bytes, String sha256, String sourceUrl) { }

	public Optional<Logo> read(String domain) {
		if (domain == null || !domain.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+")) {
			return Optional.empty();
		}
		return read(domain, URI.create("https://" + domain + "/"));
	}

	/** Starts from the given home page; tests point it at a local server. */
	Optional<Logo> read(String domain, URI home) {
		Set<URI> candidates = new LinkedHashSet<>();
		URI base = home;
		try {
			WebPageFetcher.Page page = fetcher.fetch(home);
			if (onSite(page.uri(), domain)) {
				base = page.uri();
				candidates.addAll(declared(page.html(), base, domain));
			}
		}
		catch (ProviderException exception) {
			// The home page couldn't be read; the conventional icon may still be there.
		}
		candidates.add(base.resolve("/favicon.ico"));
		int tries = 0;
		for (URI candidate : candidates) {
			if (tries++ >= MAX_TRIES) break;
			try {
				WebPageFetcher.Image image = fetcher.fetchImage(candidate, uri -> onSite(uri, domain), MAX_BYTES);
				String type = type(image.bytes());
				if (type != null) return Optional.of(new Logo(type, image.bytes(), sha256(image.bytes()), image.uri().toString()));
			}
			catch (ProviderException exception) {
				// Try the next one.
			}
		}
		return Optional.empty();
	}

	/** Icons the page declares, best first, resolved and limited to the employer's domain. */
	static List<URI> declared(String html, URI page, String domain) {
		record Icon(URI uri, int rank, int size) { }
		List<Icon> icons = new ArrayList<>();
		Matcher link = LINK.matcher(html == null ? "" : html);
		while (link.find()) {
			String tag = link.group();
			String rel = attribute(tag, "rel").toLowerCase(Locale.ROOT);
			String href = attribute(tag, "href");
			if (href.isBlank() || !(rel.contains("icon"))) continue;
			if (rel.contains("mask-icon") || href.toLowerCase(Locale.ROOT).matches(".*\\.svg([?#].*)?")
					|| attribute(tag, "type").toLowerCase(Locale.ROOT).contains("svg")) {
				continue;
			}
			URI uri;
			try {
				uri = page.resolve(href.strip().replace("&amp;", "&"));
			}
			catch (IllegalArgumentException exception) {
				continue;
			}
			if (!onSite(uri, domain)) continue;
			int rank = rel.contains("apple-touch-icon") ? 0 : 1;
			int size = 0;
			Matcher sizes = Pattern.compile("(\\d{1,4})x\\d{1,4}").matcher(attribute(tag, "sizes"));
			while (sizes.find()) size = Math.max(size, Integer.parseInt(sizes.group(1)));
			icons.add(new Icon(uri, rank, size));
		}
		icons.sort((a, b) -> a.rank() != b.rank() ? Integer.compare(a.rank(), b.rank()) : Integer.compare(b.size(), a.size()));
		return icons.stream().map(Icon::uri).distinct().toList();
	}

	/** The image type the bytes start with, or null for anything else (SVG and HTML included). */
	static String type(byte[] bytes) {
		if (bytes == null || bytes.length < 12) return null;
		if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') return "image/png";
		if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) return "image/jpeg";
		if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8') return "image/gif";
		if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F' && bytes[8] == 'W' && bytes[9] == 'E'
				&& bytes[10] == 'B' && bytes[11] == 'P') {
			return "image/webp";
		}
		if (bytes[0] == 0 && bytes[1] == 0 && bytes[2] == 1 && bytes[3] == 0) return "image/x-icon";
		return null;
	}

	static boolean onSite(URI uri, String domain) {
		String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
		String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
		return (scheme.equals("https") || scheme.equals("http")) && (host.equals(domain) || host.endsWith("." + domain));
	}

	private static String attribute(String tag, String name) {
		Matcher matcher = Pattern.compile("\\b" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", Pattern.CASE_INSENSITIVE)
				.matcher(tag);
		if (!matcher.find()) return "";
		return matcher.group(1) != null ? matcher.group(1) : matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		}
		catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
