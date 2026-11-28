package com.lumio.resume.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.junit.jupiter.api.Test;

class ResumeDocumentExtractorTest {
	private final PdfResumeExtractor pdf = new PdfResumeExtractor();
	private final DocxResumeExtractor docx = new DocxResumeExtractor();

	@Test
	void extractsMultiPagePdfTextAndPreservesSectionLines() throws Exception {
		String text = pdf.extract(pdf("PROFILE\nSoftware Engineer", "EXPERIENCE\nLumio Labs"), 10, 10_000);
		assertThat(text).contains("PROFILE", "Software Engineer", "EXPERIENCE", "Lumio Labs");
		assertThat(text).contains("PROFILE\nSoftware Engineer");
	}

	@Test
	void classifiesEmptyAndImageOnlyPdfWithoutReportingSuccess() throws Exception {
		assertThatThrownBy(() -> pdf.extract(emptyPdf(), 10, 10_000))
				.isInstanceOf(ResumeExtractionException.class)
				.satisfies(error -> assertThat(((ResumeExtractionException) error).status())
						.isEqualTo(ResumeExtractionStatus.MANUAL_REVIEW));
		assertThatThrownBy(() -> pdf.extract(scannedPdf(), 10, 10_000))
				.isInstanceOf(ResumeExtractionException.class)
				.satisfies(error -> assertThat(((ResumeExtractionException) error).status())
						.isEqualTo(ResumeExtractionStatus.NEEDS_OCR));
	}

	@Test
	void reportsMalformedEncryptedAndOverPageLimitPdfsSafely() throws Exception {
		assertStatus(() -> pdf.extract(new byte[] {1, 2, 3}, 10, 10_000), ResumeExtractionStatus.MANUAL_REVIEW);
		assertStatus(() -> pdf.extract(encryptedPdf(), 10, 10_000), ResumeExtractionStatus.MANUAL_REVIEW);
		assertStatus(() -> pdf.extract(pdf("one", "two"), 1, 10_000), ResumeExtractionStatus.MANUAL_REVIEW);
	}

	@Test
	void extractsDocxParagraphsTablesHeadersFootersAndBullets() throws Exception {
		String text = docx.extract(docx(), 10, 10_000);
		assertThat(text).contains("Candidate Name", "SKILLS", "Java", "EDUCATION", "University", "Contact");
		assertThat(text).contains("• Spring Boot");
		assertThat(text).contains("SKILLS | Java");
		assertThat(text.indexOf("Candidate Name")).isLessThan(text.indexOf("PROFILE"));
	}

	@Test
	void reportsEmptyMalformedAndOversizedDocxTextSafely() throws Exception {
		assertStatus(() -> docx.extract(emptyDocx(), 10, 10_000), ResumeExtractionStatus.MANUAL_REVIEW);
		assertStatus(() -> docx.extract(new byte[] {1, 2, 3}, 10, 10_000), ResumeExtractionStatus.MANUAL_REVIEW);
		assertStatus(() -> docx.extract(docx(), 10, 4), ResumeExtractionStatus.MANUAL_REVIEW);
	}

	private static void assertStatus(ThrowingCall call, ResumeExtractionStatus expected) {
		assertThatThrownBy(call::run).isInstanceOf(ResumeExtractionException.class)
				.satisfies(error -> assertThat(((ResumeExtractionException) error).status()).isEqualTo(expected));
	}

	private static byte[] pdf(String... pages) throws Exception {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			for (String value : pages) {
				PDPage page = new PDPage(PDRectangle.LETTER);
				document.addPage(page);
				try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
					stream.beginText();
					stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
					stream.newLineAtOffset(50, 720);
					stream.setLeading(14);
					for (String line : value.split("\\n")) {
						stream.showText(line);
						stream.newLine();
					}
					stream.endText();
				}
			}
			document.save(output);
			return output.toByteArray();
		}
	}

	private static byte[] emptyPdf() throws Exception {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			document.addPage(new PDPage());
			document.save(output);
			return output.toByteArray();
		}
	}

	private static byte[] scannedPdf() throws Exception {
		BufferedImage image = new BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB);
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			PDPage page = new PDPage();
			document.addPage(page);
			var imageObject = org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(document, image);
			try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
				stream.drawImage(imageObject, 20, 20, 40, 40);
			}
			document.save(output);
			return output.toByteArray();
		}
	}

	private static byte[] encryptedPdf() throws Exception {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			document.addPage(new PDPage());
			document.protect(new StandardProtectionPolicy("owner", "secret", new AccessPermission()));
			document.save(output);
			return output.toByteArray();
		}
	}

	private static byte[] docx() throws Exception {
		try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			document.createHeader(HeaderFooterType.DEFAULT).createParagraph().createRun().setText("Candidate Name");
			document.createParagraph().createRun().setText("PROFILE");
			document.createParagraph().createRun().setText("Experienced software engineer with substantial project history.");
			document.createParagraph().createRun().setText("• Spring Boot");
			var table = document.createTable(1, 2);
			table.getRow(0).getCell(0).setText("SKILLS");
			table.getRow(0).getCell(1).setText("Java");
			document.createParagraph().createRun().setText("EDUCATION");
			document.createParagraph().createRun().setText("University");
			document.createFooter(HeaderFooterType.DEFAULT).createParagraph().createRun().setText("Contact");
			document.write(output);
			return output.toByteArray();
		}
	}

	private static byte[] emptyDocx() throws Exception {
		try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			document.write(output);
			return output.toByteArray();
		}
	}

	@FunctionalInterface private interface ThrowingCall { Object run() throws Exception; }
}
