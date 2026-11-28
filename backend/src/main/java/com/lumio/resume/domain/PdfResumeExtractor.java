package com.lumio.resume.domain;

import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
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

	private static final class LimitedTextStripper extends PDFTextStripper {
		private final int limit;
		private int extractedCharacters;

		private LimitedTextStripper(int limit) throws IOException {
			this.limit = limit;
		}

		@Override
		protected void writeString(String text) throws IOException {
			extractedCharacters += text.length();
			if (extractedCharacters > limit) throw new TextLimitException();
			super.writeString(text);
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
