package com.lumio.resume.domain;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.StringJoiner;

import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHyperlinkRun;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFSDT;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.springframework.stereotype.Component;

@Component
public final class DocxResumeExtractor implements ResumeDocumentExtractor {
	@Override public boolean supports(String extension) { return "docx".equalsIgnoreCase(extension); }

	@Override
	public String extract(byte[] bytes, int maxPages, int maxCharacters) throws ResumeExtractionException {
		StringBuilder text = new StringBuilder();
		try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
			for (var header : document.getHeaderList()) {
				for (IBodyElement element : header.getBodyElements()) appendElement(element, text, maxCharacters);
			}
			for (IBodyElement element : document.getBodyElements()) appendElement(element, text, maxCharacters);
			for (var footer : document.getFooterList()) {
				for (IBodyElement element : footer.getBodyElements()) appendElement(element, text, maxCharacters);
			}
			String normalized = new ResumeTextNormalizer().normalize(text.toString());
			if (normalized.isBlank()) throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "EMPTY_DOCX");
			if (normalized.length() > maxCharacters) {
				throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "TEXT_LIMIT_EXCEEDED");
			}
			return normalized;
		} catch (ResumeExtractionException exception) {
			throw exception;
		} catch (IOException | RuntimeException exception) {
			throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "MALFORMED_DOCX", exception);
		}
	}

	private static void appendElement(IBodyElement element, StringBuilder out, int maxCharacters)
			throws ResumeExtractionException {
		if (element instanceof XWPFParagraph paragraph) {
			String value = withHiddenLinks(paragraph);
			if (paragraph.getNumID() != null && !value.isBlank()) append(out, "• " + value, maxCharacters);
			else append(out, value, maxCharacters);
		} else if (element instanceof XWPFTable table) {
			for (var row : table.getRows()) {
				StringJoiner cells = new StringJoiner(" | ");
				for (XWPFTableCell cell : row.getTableCells()) {
					StringBuilder cellText = new StringBuilder();
					for (IBodyElement child : cell.getBodyElements()) appendElement(child, cellText, maxCharacters);
					cells.add(new ResumeTextNormalizer().normalize(cellText.toString()).replace('\n', ' '));
				}
				append(out, cells.toString(), maxCharacters);
			}
		} else if (element instanceof XWPFSDT structuredContent) {
			append(out, structuredContent.getContent().getText(), maxCharacters);
		}
	}

	private static String withHiddenLinks(XWPFParagraph paragraph) {
		String value = paragraph.getText();
		if (value.isBlank()) return value;
		for (var run : paragraph.getRuns()) {
			if (!(run instanceof XWPFHyperlinkRun hyperlink)) continue;
			var link = hyperlink.getHyperlink(paragraph.getDocument());
			if (link != null && ResumeLinks.hidden(value, link.getURL())) value += " | " + link.getURL();
		}
		return value;
	}

	private static void append(StringBuilder out, String value, int maxCharacters) throws ResumeExtractionException {
		if (value == null || value.isBlank()) return;
		if ((long) out.length() + value.length() + 1 > maxCharacters) {
			throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "TEXT_LIMIT_EXCEEDED");
		}
		out.append(value).append('\n');
	}
}
