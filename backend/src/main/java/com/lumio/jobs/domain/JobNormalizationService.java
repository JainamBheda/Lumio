package com.lumio.jobs.domain;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Deterministic cleanup and identity helpers for provider supplied job records. */
@Service
public class JobNormalizationService {
	private static final Pattern SCRIPT_STYLE = Pattern.compile("(?is)<(script|style)[^>]*>.*?</\\1>");
	private static final Pattern TAG = Pattern.compile("(?s)<[^>]*>");
	private static final Pattern SPACE = Pattern.compile("[\\p{Z}\\s]+");
	private static final Set<String> TRACKING_PARAMETERS = Set.of("gclid", "dclid", "fbclid", "msclkid", "yclid",
		"ref", "referrer", "referral", "referralcode", "campaign", "campaignid", "trk", "tracking",
		"mc_cid", "mc_eid", "igshid", "vero_conv", "vero_id");

	public NormalizedJob normalize(String title, String company, String location, String description, String url) {
		String normalizedTitle = normalizeText(title).toLowerCase(Locale.ROOT);
		String normalizedCompany = normalizeCompany(company);
		String normalizedLocation = normalizeText(location).replaceAll(",+", " ").replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
		String normalizedDescription = normalizeDescription(description);
		String canonicalUrl = normalizeUrl(url);
		return new NormalizedJob(normalizeText(title), normalizedTitle, normalizedCompany,
			normalizedLocation, normalizedDescription, canonicalUrl,
			fingerprint(normalizedCompany, normalizedTitle, normalizedLocation, normalizedDescription));
	}

	public String normalizeCompany(String value) {
		String company = normalizeText(value).toLowerCase(Locale.ROOT).replace("&", " and ")
			.replaceAll("[.,]+", " ").replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("\\s+", " ").strip();
		return company.replaceAll("\\s+(incorporated|inc|corporation|corp|limited|ltd|llc|private limited|pvt ltd)$", "").strip();
	}

	public String normalizeText(String value) {
		if (value == null || value.isBlank()) return "";
		return SPACE.matcher(Normalizer.normalize(value, Normalizer.Form.NFKC).strip()).replaceAll(" ");
	}

	public String normalizeDescription(String value) {
		if (value == null || value.isBlank()) return "";
		String cleaned = SCRIPT_STYLE.matcher(value).replaceAll(" ");
		cleaned = TAG.matcher(cleaned).replaceAll(" ");
		cleaned = cleaned.replace("&nbsp;", " ").replace("&#160;", " ").replace("&amp;", "&")
			.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
		return SPACE.matcher(Normalizer.normalize(cleaned, Normalizer.Form.NFKC)).replaceAll(" ").strip();
	}

	/**
	 * Plain text for display and analysis. Unlike {@link #normalizeDescription},
	 * which feeds identity fingerprints, this keeps paragraphs and list items.
	 */
	public String readableDescription(String value) {
		if (value == null || value.isBlank()) return "";
		// Some providers send markup with its angle brackets escaped.
		String text = unescape(value);
		text = SCRIPT_STYLE.matcher(text).replaceAll(" ");
		text = text.replaceAll("(?i)<li[^>]*>", "\n• ").replaceAll("(?i)</?(p|div|br|ul|ol|h[1-6]|tr|section)\\b[^>]*>", "\n");
		text = unescape(TAG.matcher(text).replaceAll(" "));
		text = Normalizer.normalize(text, Normalizer.Form.NFKC).replace("\r", "\n");
		return text.lines().map(line -> line.replaceAll("[\\p{Z}\\t]+", " ").strip())
			.filter(line -> !line.isEmpty() && !line.equals("•"))
			.collect(java.util.stream.Collectors.joining("\n"));
	}

	private static String unescape(String value) {
		return value.replace("&nbsp;", " ").replace("&#160;", " ").replace("&lt;", "<").replace("&gt;", ">")
			.replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
	}

	/** Returns null for malformed or non-HTTP URLs, preserving callers' validation decision. */
	public String normalizeUrl(String value) {
		if (value == null || value.isBlank()) return null;
		try {
			URI uri = new URI(value.strip()).normalize();
			String scheme = uri.getScheme();
			String host = uri.getHost();
			if (scheme == null || host == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
				|| uri.getUserInfo() != null) return null;
			scheme = scheme.toLowerCase(Locale.ROOT);
			host = host.toLowerCase(Locale.ROOT);
			int port = uri.getPort();
			if ((scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443)) port = -1;
			String path = uri.getRawPath();
			if (path == null || path.isEmpty()) path = "/";
			while (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
			String query = normalizedQuery(uri.getRawQuery());
			String authority = host + (port < 0 ? "" : ":" + port);
			return scheme + "://" + authority + path + (query == null ? "" : "?" + query);
		} catch (URISyntaxException | IllegalArgumentException exception) {
			return null;
		}
	}

	private static String normalizedQuery(String rawQuery) {
		if (rawQuery == null || rawQuery.isBlank()) return null;
		List<String> kept = new ArrayList<>();
		for (String pair : rawQuery.split("&")) {
			if (pair.isBlank()) continue;
			String key = pair.split("=", 2)[0];
			String decodedKey = java.net.URLDecoder.decode(key.replace("+", "%2B"), StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
			if (decodedKey.startsWith("utm_") || TRACKING_PARAMETERS.contains(decodedKey)) continue;
			kept.add(pair);
		}
		kept.sort(Comparator.naturalOrder());
		return kept.isEmpty() ? null : String.join("&", kept);
	}

	private static String fingerprint(String company, String title, String location, String description) {
		// Incomplete records are not safe content identities.
		if (company.isBlank() || title.isBlank() || location.isBlank() || description.isBlank()) return null;
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] bytes = digest.digest((company + "\n" + title + "\n" + location + "\n" + description.toLowerCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8));
			return java.util.HexFormat.of().formatHex(bytes);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
		}
	}

	public record NormalizedJob(String title, String normalizedTitle, String normalizedCompany, String normalizedLocation,
		String description, String canonicalUrl, String contentFingerprint) { }
}
