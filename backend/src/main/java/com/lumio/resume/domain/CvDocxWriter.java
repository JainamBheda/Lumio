package com.lumio.resume.domain;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.util.Locale;

import org.apache.poi.xwpf.usermodel.Borders;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STShd;

/** Writes the same CV as a Word file the candidate can keep editing. Word picks a font for any script. */
public final class CvDocxWriter {

	private static final String FONT = "Calibri";
	private static final int BULLET_INDENT = 280;
	/** A4, in twentieths of a point. */
	private static final int PAGE_WIDTH = 11906;
	private static final int PAGE_HEIGHT = 16838;

	private CvDocxWriter() {
	}

	public static byte[] write(TailoredCv cv) throws IOException {
		return write(cv, CvLook.PLAIN);
	}

	public static byte[] write(TailoredCv cv, CvLook look) throws IOException {
		double body = look.layout().text;
		// The plain look keeps the 2 cm margins it always had.
		BigInteger margin = BigInteger.valueOf(look.layout() == CvLook.Layout.CLASSIC ? 1134 : Math.round(look.layout().margin * 20));
		String accent = CvLook.Accent.hex(look.accent().rgb);
		try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			var section = document.getDocument().getBody().addNewSectPr();
			section.addNewPgSz().setW(BigInteger.valueOf(PAGE_WIDTH));
			section.getPgSz().setH(BigInteger.valueOf(PAGE_HEIGHT));
			var margins = section.addNewPgMar();
			margins.setTop(margin);
			margins.setBottom(margin);
			margins.setLeft(margin);
			margins.setRight(margin);

			if (cv.fullName() != null) header(line(document, cv.fullName(), body + 8, true), look, accent);
			if (cv.headline() != null) header(line(document, cv.headline(), body + 1, false), look, null);
			if (!cv.contact().isEmpty()) header(line(document, String.join("  |  ", cv.contact()), body - 1, false), look, null);
			for (TailoredCv.Section part : cv.sections()) {
				XWPFParagraph heading = line(document, part.heading().toUpperCase(Locale.ROOT), body + 1, true);
				heading.setSpacingBefore(200);
				heading.setSpacingAfter(60);
				heading.getRuns().get(0).setColor(accent);
				if (look.layout().banded) shade(heading, CvLook.Accent.hex(look.accent().tint()));
				else heading.setBorderBottom(Borders.SINGLE);
				heading.setKeepNext(true);
				for (String text : part.lines()) {
					if (part.lines().size() == 1) line(document, text, body, false);
					else bullet(document, text, body);
				}
				for (TailoredCv.Entry entry : part.entries()) entry(document, entry, body);
			}
			document.getProperties().getCoreProperties().setTitle(cv.fullName() == null ? "CV" : cv.fullName() + " - CV");
			document.getProperties().getCoreProperties().setCreator(cv.fullName() == null ? "" : cv.fullName());
			document.write(output);
			return output.toByteArray();
		}
	}

	private static void header(XWPFParagraph paragraph, CvLook look, String color) {
		if (look.layout().centered) paragraph.setAlignment(ParagraphAlignment.CENTER);
		if (color != null) paragraph.getRuns().get(0).setColor(color);
	}

	private static void shade(XWPFParagraph paragraph, String fill) {
		var properties = paragraph.getCTP().isSetPPr() ? paragraph.getCTP().getPPr() : paragraph.getCTP().addNewPPr();
		var shading = properties.addNewShd();
		shading.setVal(STShd.CLEAR);
		shading.setColor("auto");
		shading.setFill(fill);
	}

	private static void entry(XWPFDocument document, TailoredCv.Entry entry, double body) {
		XWPFParagraph title = line(document, entry.title().isEmpty() ? entry.detail() : entry.title(), body + 0.5, true);
		title.setSpacingBefore(80);
		title.setKeepNext(true);
		if (!entry.dates().isEmpty()) run(title, "   " + entry.dates(), body - 1, false);
		if (!entry.title().isEmpty() && !entry.detail().isEmpty()) line(document, entry.detail(), body - 1, false);
		entry.bullets().forEach(point -> bullet(document, point, body));
		if (!entry.technologies().isEmpty()) bullet(document, "Technologies: " + String.join(", ", entry.technologies()), body);
		entry.links().forEach(link -> bullet(document, link, body));
	}

	private static void bullet(XWPFDocument document, String text, double body) {
		XWPFParagraph paragraph = line(document, "\u2022 " + text, body, false);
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
