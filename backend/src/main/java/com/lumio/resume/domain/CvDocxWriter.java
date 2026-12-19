package com.lumio.resume.domain;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.util.Locale;

import org.apache.poi.xwpf.usermodel.Borders;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;

/** Writes the same CV as a Word file the candidate can keep editing. Word picks a font for any script. */
public final class CvDocxWriter {

	private static final String FONT = "Calibri";
	private static final int BULLET_INDENT = 280;
	/** A4 with 2 cm margins, in twentieths of a point. */
	private static final int PAGE_WIDTH = 11906;
	private static final int PAGE_HEIGHT = 16838;
	private static final int MARGIN = 1134;

	private CvDocxWriter() {
	}

	public static byte[] write(TailoredCv cv) throws IOException {
		try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			var section = document.getDocument().getBody().addNewSectPr();
			section.addNewPgSz().setW(BigInteger.valueOf(PAGE_WIDTH));
			section.getPgSz().setH(BigInteger.valueOf(PAGE_HEIGHT));
			var margins = section.addNewPgMar();
			margins.setTop(BigInteger.valueOf(MARGIN));
			margins.setBottom(BigInteger.valueOf(MARGIN));
			margins.setLeft(BigInteger.valueOf(MARGIN));
			margins.setRight(BigInteger.valueOf(MARGIN));

			if (cv.fullName() != null) line(document, cv.fullName(), 18, true);
			if (!cv.contact().isEmpty()) line(document, String.join("  |  ", cv.contact()), 9, false);
			for (TailoredCv.Section part : cv.sections()) {
				XWPFParagraph heading = line(document, part.heading().toUpperCase(Locale.ROOT), 11, true);
				heading.setSpacingBefore(200);
				heading.setSpacingAfter(60);
				heading.setBorderBottom(Borders.SINGLE);
				heading.setKeepNext(true);
				for (String text : part.lines()) {
					if (part.lines().size() == 1) line(document, text, 10, false);
					else bullet(document, text);
				}
				for (TailoredCv.Entry entry : part.entries()) entry(document, entry);
			}
			document.getProperties().getCoreProperties().setTitle(cv.fullName() == null ? "CV" : cv.fullName() + " - CV");
			document.getProperties().getCoreProperties().setCreator(cv.fullName() == null ? "" : cv.fullName());
			document.write(output);
			return output.toByteArray();
		}
	}

	private static void entry(XWPFDocument document, TailoredCv.Entry entry) {
		XWPFParagraph title = line(document, entry.title().isEmpty() ? entry.detail() : entry.title(), 10.5, true);
		title.setSpacingBefore(80);
		title.setKeepNext(true);
		if (!entry.dates().isEmpty()) run(title, "   " + entry.dates(), 9, false);
		if (!entry.title().isEmpty() && !entry.detail().isEmpty()) line(document, entry.detail(), 9, false);
		entry.bullets().forEach(point -> bullet(document, point));
		if (!entry.technologies().isEmpty()) bullet(document, "Technologies: " + String.join(", ", entry.technologies()));
		entry.links().forEach(link -> bullet(document, link));
	}

	private static void bullet(XWPFDocument document, String text) {
		XWPFParagraph paragraph = line(document, "\u2022 " + text, 10, false);
		paragraph.setIndentationLeft(BULLET_INDENT);
		paragraph.setIndentationHanging(BULLET_INDENT / 2);
	}

	private static XWPFParagraph line(XWPFDocument document, String text, double size, boolean strong) {
		XWPFParagraph paragraph = document.createParagraph();
		paragraph.setSpacingAfter(20);
		run(paragraph, text, size, strong);
		return paragraph;
	}

	private static void run(XWPFParagraph paragraph, String text, double size, boolean strong) {
		XWPFRun run = paragraph.createRun();
		run.setFontFamily(FONT);
		run.setFontSize(size);
		run.setBold(strong);
		// Control characters can't be stored in a Word file.
		run.setText(text.replaceAll("[\\p{Cc}]", " "));
	}
}
