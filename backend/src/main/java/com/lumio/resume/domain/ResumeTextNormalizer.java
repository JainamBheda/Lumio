package com.lumio.resume.domain;

import java.text.Normalizer;

/** Normalizes layout noise while retaining paragraphs, headings, and list lines. */
public final class ResumeTextNormalizer {
	public String normalize(String source) {
		if (source == null || source.isBlank()) return "";
		String normalized = Normalizer.normalize(source, Normalizer.Form.NFC)
				.replace("\r\n", "\n").replace('\r', '\n').replace('\u00a0', ' ')
				.replaceAll("[\\t\\x0B\\f ]+", " ");
		String[] lines = normalized.split("\\n", -1);
		StringBuilder output = new StringBuilder(normalized.length());
		int blankLines = 0;
		boolean hasContent = false;
		for (String raw : lines) {
			String line = raw.strip();
			if (line.isEmpty()) {
				if (hasContent && blankLines < 2) blankLines++;
				continue;
			}
			if (hasContent) {
				output.append('\n');
				for (int index = 0; index < blankLines; index++) output.append('\n');
			}
			output.append(line);
			hasContent = true;
			blankLines = 0;
		}
		while (output.length() > 0 && output.charAt(output.length() - 1) == '\n') output.setLength(output.length() - 1);
		return output.toString();
	}
}
