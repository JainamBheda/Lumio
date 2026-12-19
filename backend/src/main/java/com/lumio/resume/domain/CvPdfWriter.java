package com.lumio.resume.domain;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;

/**
 * Prints a CV as a plain one-column PDF with real text, so people and application systems read the same thing. The font
 * (Liberation Sans, from PDFBox, SIL Open Font License) is embedded and covers Latin, Greek and Cyrillic letters.
 */
public final class CvPdfWriter {

	/** The CV has letters the font can't print, such as Devanagari. Leaving them out would change what it says. */
	public static final class UnprintableException extends Exception { }

	private static final String FONT = "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";
	private static final float MARGIN = 50;
	private static final float WIDTH = PDRectangle.A4.getWidth() - 2 * MARGIN;
	private static final float TEXT = 10;
	private static final float INDENT = 12;

	private final PDDocument document;
	private final PDFont font;
	private PDPageContentStream page;
	private float y;

	private CvPdfWriter(PDDocument document, PDFont font) {
		this.document = document;
		this.font = font;
	}

	public static byte[] write(TailoredCv cv) throws IOException, UnprintableException {
		try (PDDocument document = new PDDocument(); InputStream ttf = PDDocument.class.getResourceAsStream(FONT);
				ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			if (ttf == null) throw new IOException("The PDF font is missing.");
			var writer = new CvPdfWriter(document, PDType0Font.load(document, ttf, true));
			writer.print(cv);
			document.getDocumentInformation().setTitle(cv.fullName() == null ? "CV" : cv.fullName() + " - CV");
			document.getDocumentCatalog().setLanguage("en-IN");
			document.save(output);
			return output.toByteArray();
		}
	}

	private void print(TailoredCv cv) throws IOException, UnprintableException {
		newPage();
		try {
			if (cv.fullName() != null) paragraph(cv.fullName(), 18, true, 0);
			if (!cv.contact().isEmpty()) paragraph(String.join("  |  ", cv.contact()), 9, false, 0);
			for (TailoredCv.Section section : cv.sections()) {
				heading(section.heading());
				// A lone line reads as text; several are a list.
				for (String line : section.lines()) {
					if (section.lines().size() == 1) paragraph(line, TEXT, false, 0);
					else bullet(line);
				}
				for (TailoredCv.Entry entry : section.entries()) entry(entry);
			}
		}
		finally {
			page.close();
		}
	}

	private void entry(TailoredCv.Entry entry) throws IOException, UnprintableException {
		room(3);
		titled(entry.title().isEmpty() ? entry.detail() : entry.title(), entry.dates());
		if (!entry.title().isEmpty() && !entry.detail().isEmpty()) paragraph(entry.detail(), 9, false, 0);
		for (String point : entry.bullets()) bullet(point);
		// As points, not bare lines: parsers take a bare line in this place for the next job.
		if (!entry.technologies().isEmpty()) bullet("Technologies: " + String.join(", ", entry.technologies()));
		for (String link : entry.links()) bullet(link);
		y -= 5;
	}

	private void heading(String text) throws IOException, UnprintableException {
		room(4);
		y -= 8;
		paragraph(text.toUpperCase(java.util.Locale.ROOT), 11, true, 0);
		page.setLineWidth(0.5f);
		// Below the letters: y is the line they stand on.
		page.moveTo(MARGIN, y - 4);
		page.lineTo(MARGIN + WIDTH, y - 4);
		page.stroke();
		y -= 7;
	}

	/** The title with its dates at the right edge; the title wraps before it reaches them. */
	private void titled(String title, String dates) throws IOException, UnprintableException {
		String when = printable(dates);
		float space = when.isEmpty() ? 0 : width(when, 9) + 12;
		List<String> lines = wrap(printable(title), TEXT + 0.5f, WIDTH - space);
		for (int line = 0; line < lines.size(); line++) {
			step(TEXT + 0.5f);
			text(lines.get(line), MARGIN, TEXT + 0.5f, true);
			if (line == 0 && !when.isEmpty()) text(when, MARGIN + WIDTH - width(when, 9), 9, false);
		}
	}

	private void bullet(String value) throws IOException, UnprintableException {
		List<String> lines = wrap(printable(value), TEXT, WIDTH - INDENT);
		for (int line = 0; line < lines.size(); line++) {
			step(TEXT);
			if (line == 0) text("\u2022", MARGIN + 2, TEXT, false);
			text(lines.get(line), MARGIN + INDENT, TEXT, false);
		}
	}

	private void paragraph(String value, float size, boolean strong, float indent) throws IOException, UnprintableException {
		for (String line : wrap(printable(value), size, WIDTH - indent)) {
			step(size);
			text(line, MARGIN + indent, size, strong);
		}
	}

	private void text(String value, float x, float size, boolean strong) throws IOException {
		page.beginText();
		page.setFont(font, size);
		// The bundled font has one weight, so headings get a thin outline of the same colour.
		page.setRenderingMode(strong ? RenderingMode.FILL_STROKE : RenderingMode.FILL);
		page.setLineWidth(size / 40);
		page.newLineAtOffset(x, y);
		page.showText(value);
		page.endText();
	}

	/** Moves down one line of this size, onto a new page when there is no room left. */
	private void step(float size) throws IOException {
		float height = size * 1.35f;
		if (y - height < MARGIN) newPage();
		y -= height;
	}

	/** Keeps a heading or title with the lines that follow it. */
	private void room(int lines) throws IOException {
		if (y - lines * TEXT * 1.35f < MARGIN) newPage();
	}

	private void newPage() throws IOException {
		if (page != null) page.close();
		PDPage next = new PDPage(PDRectangle.A4);
		document.addPage(next);
		page = new PDPageContentStream(document, next);
		y = PDRectangle.A4.getHeight() - MARGIN;
	}

	private List<String> wrap(String value, float size, float limit) throws IOException {
		List<String> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : value.split(" ")) {
			String rest = word;
			if (!line.isEmpty() && width(line + " " + word, size) > limit) {
				lines.add(line.toString());
				line.setLength(0);
			}
			// A link longer than the line is cut where it has to be.
			while (line.isEmpty() && width(rest, size) > limit) {
				int end = rest.length() - 1;
				while (end > 1 && width(rest.substring(0, end), size) > limit) end--;
				lines.add(rest.substring(0, end));
				rest = rest.substring(end);
			}
			if (!line.isEmpty()) line.append(' ');
			line.append(rest);
		}
		if (!line.isEmpty()) lines.add(line.toString());
		return lines;
	}

	private float width(String value, float size) throws IOException {
		return font.getStringWidth(value) / 1000 * size;
	}

	/**
	 * The text as this font can print it. The rupee sign isn't in it and becomes "Rs"; pictures such as emoji are left
	 * out. Any other character it lacks is part of what the candidate wrote, so the PDF is refused instead.
	 */
	private String printable(String value) throws UnprintableException {
		String text = (value == null ? "" : value).replaceAll("\u20B9\\s*", "Rs ").replaceAll("[\\p{Z}\\s]+", " ")
				.replaceAll("[\\p{Cc}\\p{Cf}]", "").strip();
		StringBuilder result = new StringBuilder();
		for (int at = 0; at < text.length(); at += Character.charCount(text.codePointAt(at))) {
			int point = text.codePointAt(at);
			String character = Character.toString(point);
			if (has(character)) {
				result.append(character);
			}
			else if (Character.getType(point) != Character.OTHER_SYMBOL && Character.getType(point) != Character.MODIFIER_SYMBOL
					&& point != 0xFE0F) {
				throw new UnprintableException();
			}
		}
		return result.toString().replaceAll(" {2,}", " ").strip();
	}

	private boolean has(String character) {
		try {
			font.encode(character);
			return true;
		}
		catch (IOException | IllegalArgumentException | UnsupportedOperationException missing) {
			return false;
		}
	}
}
