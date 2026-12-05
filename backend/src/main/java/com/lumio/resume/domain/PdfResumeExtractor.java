package com.lumio.resume.domain;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;

@Component
public final class PdfResumeExtractor implements ResumeDocumentExtractor {
	@Override public boolean supports(String extension) { return "pdf".equalsIgnoreCase(extension); }

	@Override
	public String extract(byte[] bytes, int maxPages, int maxCharacters) throws ResumeExtractionException {
		try (PDDocument document = Loader.loadPDF(bytes)) {
			if (document.isEncrypted()) throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "ENCRYPTED_PDF");
			if (document.getNumberOfPages() > maxPages) throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "PAGE_LIMIT_EXCEEDED");
			PDFTextStripper stripper = new LimitedTextStripper(maxCharacters);
			stripper.setSortByPosition(true);
			String text = stripper.getText(document);
			String normalized = new ResumeTextNormalizer().normalize(text);
			if (normalized.codePointCount(0, normalized.length()) < 30) {
				boolean hasImages = hasImages(document);
				throw new ResumeExtractionException(hasImages ? ResumeExtractionStatus.NEEDS_OCR
						: ResumeExtractionStatus.MANUAL_REVIEW, hasImages ? "SCANNED_PDF" : "EMPTY_PDF");
			}
			if (normalized.length() > maxCharacters) throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "TEXT_LIMIT_EXCEEDED");
			return normalized;
		} catch (ResumeExtractionException exception) {
			throw exception;
		} catch (org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException exception) {
			throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "ENCRYPTED_PDF", exception);
		} catch (TextLimitException exception) {
			throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "TEXT_LIMIT_EXCEEDED", exception);
		} catch (IOException | RuntimeException exception) {
			throw new ResumeExtractionException(ResumeExtractionStatus.MANUAL_REVIEW, "MALFORMED_PDF", exception);
		}
	}

	/** A link's clickable area, measured from the top left of the page like the text positions. */
	private record Link(float left, float right, float top, float bottom, String url) {
		private boolean covers(TextPosition position) {
			float x = position.getXDirAdj() + position.getWidthDirAdj() / 2;
			float baseline = position.getYDirAdj();
			return x >= left && x <= right && baseline >= top && baseline <= bottom + 2;
		}
	}

	private static final class LimitedTextStripper extends PDFTextStripper {
		private final int limit;
		private int extractedCharacters;
		private final List<Link> links = new ArrayList<>();
		private final Set<String> lineLinks = new LinkedHashSet<>();
		private final StringBuilder line = new StringBuilder();

		private LimitedTextStripper(int limit) throws IOException {
			this.limit = limit;
		}

		@Override
		protected void startPage(PDPage page) throws IOException {
			links.clear();
			if (page.getRotation() != 0) return;
			var box = page.getCropBox();
			for (var annotation : page.getAnnotations()) {
				if (!(annotation instanceof PDAnnotationLink link) || !(link.getAction() instanceof PDActionURI action)) continue;
				var area = link.getRectangle();
				if (area == null || action.getURI() == null) continue;
				links.add(new Link(area.getLowerLeftX() - box.getLowerLeftX(), area.getUpperRightX() - box.getLowerLeftX(),
						box.getUpperRightY() - area.getUpperRightY(), box.getUpperRightY() - area.getLowerLeftY(), action.getURI().strip()));
			}
		}

		@Override
		protected void writeString(String text, List<TextPosition> positions) throws IOException {
			for (Link link : links) {
				if (positions.stream().anyMatch(link::covers)) lineLinks.add(link.url());
			}
			line.append(text).append(' ');
			writeString(text);
		}

		@Override
		protected void writeString(String text) throws IOException {
			extractedCharacters += text.length();
			if (extractedCharacters > limit) throw new TextLimitException();
			super.writeString(text);
		}

		@Override
		protected void writeLineSeparator() throws IOException {
			writeHiddenLinks();
			super.writeLineSeparator();
		}

		@Override
		protected void writePageEnd() throws IOException {
			writeHiddenLinks();
			super.writePageEnd();
		}

		/** Appends addresses the finished line only linked to, so the parser can read them. */
		private void writeHiddenLinks() throws IOException {
			for (String url : lineLinks) {
				if (ResumeLinks.hidden(line.toString(), url)) writeString(" | " + url);
			}
			lineLinks.clear();
			line.setLength(0);
		}
	}

	private static final class TextLimitException extends IOException { }

	private static boolean hasImages(PDDocument document) {
		try {
			for (var page : document.getPages()) {
				if (page.getResources() == null) continue;
				for (var name : page.getResources().getXObjectNames()) {
					if (page.getResources().getXObject(name) instanceof org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject) return true;
				}
			}
		} catch (IOException ignored) {
			return false;
		}
		return false;
	}
}
