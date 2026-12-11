package com.lumio.outreach.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The HTML part of an outgoing email, built by Lumio from the plain text the candidate approved: every character is
 * escaped, blank lines make paragraphs, lines starting with "- " or "• " make a list, and web addresses become links.
 * Nothing from a model or a listing is ever inserted as HTML.
 */
public final class EmailHtml {

	private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"']+");
	private static final Pattern BULLET = Pattern.compile("^\\s*(?:[-•*])\\s+(.*)$");
	private static final String BODY_STYLE = "font-family:Arial,Helvetica,sans-serif;font-size:14px;line-height:1.5;color:#111827";
	private static final String FOOTER_STYLE = "margin-top:24px;font-size:12px;line-height:1.4;color:#6b7280";

	private EmailHtml() {
	}

	public static String render(String text, String footer) {
		StringBuilder html = new StringBuilder("<!DOCTYPE html><html><body><div dir=\"auto\" style=\"")
				.append(BODY_STYLE).append("\">");
		for (String block : (text == null ? "" : text.replace("\r\n", "\n").strip()).split("\\n\\s*\\n")) {
			if (!block.isBlank()) html.append(block(block));
		}
		if (footer != null && !footer.isBlank()) {
			html.append("<p style=\"").append(FOOTER_STYLE).append("\">").append(inline(footer.strip())).append("</p>");
		}
		return html.append("</div></body></html>").toString();
	}

	private static String block(String block) {
		StringBuilder out = new StringBuilder();
		List<String> paragraph = new ArrayList<>();
		List<String> items = new ArrayList<>();
		for (String line : block.split("\\n")) {
			Matcher bullet = BULLET.matcher(line);
			if (bullet.matches()) {
				flushParagraph(out, paragraph);
				items.add(bullet.group(1).strip());
			}
			else {
				flushList(out, items);
				paragraph.add(line.strip());
			}
		}
		flushParagraph(out, paragraph);
		flushList(out, items);
		return out.toString();
	}

	private static void flushParagraph(StringBuilder out, List<String> lines) {
		if (lines.isEmpty()) return;
		out.append("<p style=\"margin:0 0 12px\">");
		for (int i = 0; i < lines.size(); i++) {
			if (i > 0) out.append("<br>");
			out.append(inline(lines.get(i)));
		}
		out.append("</p>");
		lines.clear();
	}

	private static void flushList(StringBuilder out, List<String> items) {
		if (items.isEmpty()) return;
		out.append("<ul style=\"margin:0 0 12px;padding-left:20px\">");
		for (String item : items) out.append("<li>").append(inline(item)).append("</li>");
		out.append("</ul>");
		items.clear();
	}

	/** Escapes a line and turns web addresses into links. */
	static String inline(String line) {
		StringBuilder out = new StringBuilder();
		Matcher url = URL.matcher(line);
		int at = 0;
		while (url.find()) {
			String link = url.group();
			// Sentence punctuation after an address is not part of it.
			int end = link.length();
			while (end > 0 && ".,;:!?)".indexOf(link.charAt(end - 1)) >= 0) end--;
			link = link.substring(0, end);
			out.append(escape(line.substring(at, url.start())));
			out.append("<a href=\"").append(escape(link)).append("\">").append(escape(link)).append("</a>");
			at = url.start() + end;
		}
		out.append(escape(line.substring(at)));
		return out.toString();
	}

	static String escape(String value) {
		StringBuilder out = new StringBuilder(value.length());
		for (char c : value.toCharArray()) {
			switch (c) {
				case '&' -> out.append("&amp;");
				case '<' -> out.append("&lt;");
				case '>' -> out.append("&gt;");
				case '"' -> out.append("&quot;");
				case '\'' -> out.append("&#39;");
				default -> out.append(c);
			}
		}
		return out.toString();
	}
}
