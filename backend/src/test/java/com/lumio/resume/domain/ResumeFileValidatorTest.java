package com.lumio.resume.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;

class ResumeFileValidatorTest {
	private static final String CONTENT_TYPES = """
			<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
				<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
				<Default Extension="xml" ContentType="application/xml"/>
				<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
			</Types>
			""";
	private static final String ROOT_RELS = """
			<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
				<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
			</Relationships>
			""";
	private static final String DOCUMENT = """
			<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p/></w:body></w:document>
			""";

	@Test
	void acceptsParsedPdfAndSanitizesClientFilenamePath() throws Exception {
		var validated = validator().validate(file("C:\\fakepath\\resume.pdf", ResumeFileValidator.PDF_MIME, validPdf()));

		assertThat(validated.originalFilename()).isEqualTo("resume.pdf");
		assertThat(validated.extension()).isEqualTo("pdf");
		assertThat(validated.malwareScanStatus()).isEqualTo(MalwareScanStatus.NOT_CONFIGURED);
	}

	@Test
	void acceptsStructurallyValidDocx() throws Exception {
		var validated = validator().validate(file("resume.docx", ResumeFileValidator.DOCX_MIME, validDocx()));

		assertThat(validated.extension()).isEqualTo("docx");
	}

	@Test
	void rejectsInvalidPdfAndMismatchedDeclaredMime() {
		assertInvalid(file("resume.pdf", ResumeFileValidator.PDF_MIME, "not a pdf".getBytes(StandardCharsets.UTF_8)));
		assertInvalid(file("resume.pdf", ResumeFileValidator.PDF_MIME,
				new byte[] {'M', 'Z', 0, 0, 0, 0, 0, 0, 0, 0, 0, 0}));
		assertInvalid(file("resume.pdf", "application/octet-stream", new byte[] {'%', 'P', 'D', 'F', '-'}));
		assertInvalid(file("resume.exe", "application/pdf", new byte[] {'%', 'P', 'D', 'F', '-'}));
	}

	@Test
	void rejectsEmptyFile() {
		assertInvalid(file("resume.pdf", ResumeFileValidator.PDF_MIME, new byte[0]));
	}

	@Test
	void rejectsMalformedDocxXmlMacroPartsAndTruncatedArchives() throws Exception {
		assertInvalid(file("resume.docx", ResumeFileValidator.DOCX_MIME,
				zipDocx(DOCUMENT.replace("<w:p/>", "<w:p>"), false)));
		assertInvalid(file("resume.docx", ResumeFileValidator.DOCX_MIME, zipDocx(DOCUMENT, true)));
		byte[] truncated = validDocx();
		assertInvalid(file("resume.docx", ResumeFileValidator.DOCX_MIME,
				java.util.Arrays.copyOf(truncated, truncated.length - 24)));
	}

	@Test
	void rejectsOversizedFileBeforeParsing() throws Exception {
		ResumeFileValidator small = new ResumeFileValidator(DataSize.ofBytes(8), scanner(ResumeMalwareScanner.ScanResult.CLEAN));
		assertThatThrownBy(() -> small.validate(file("resume.pdf", ResumeFileValidator.PDF_MIME, new byte[9])))
				.isInstanceOf(ApiException.class)
				.satisfies(error -> assertThat(((ApiException) error).code()).isEqualTo(ErrorCodes.FILE_TOO_LARGE));
	}

	@Test
	void rejectsDocxWithExcessiveDecompressedContent() throws Exception {
		byte[] archive = zipDocxWithLargePart(26 * 1024 * 1024);
		assertThat(archive.length).isLessThan(1024 * 1024);
		assertInvalid(file("resume.docx", ResumeFileValidator.DOCX_MIME, archive));
	}

	@Test
	void rejectsFilesReportedAsInfected() throws Exception {
		ResumeFileValidator infected = new ResumeFileValidator(DataSize.ofMegabytes(1),
				scanner(ResumeMalwareScanner.ScanResult.INFECTED));
		assertThatThrownBy(() -> infected.validate(file("resume.pdf", ResumeFileValidator.PDF_MIME, validPdf())))
				.isInstanceOf(ApiException.class)
				.satisfies(error -> assertThat(((ApiException) error).code()).isEqualTo(ErrorCodes.INVALID_RESUME_FILE));
	}

	private static ResumeFileValidator validator() {
		return new ResumeFileValidator(DataSize.ofMegabytes(1), scanner(ResumeMalwareScanner.ScanResult.NOT_CONFIGURED));
	}

	private static ResumeMalwareScanner scanner(ResumeMalwareScanner.ScanResult result) {
		return content -> result;
	}

	private static MockMultipartFile file(String filename, String mimeType, byte[] content) {
		return new MockMultipartFile("file", filename, mimeType, content);
	}

	private static byte[] validPdf() throws Exception {
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			document.addPage(new PDPage());
			document.save(output);
			return output.toByteArray();
		}
	}

	private static byte[] validDocx() throws Exception { return zipDocx(DOCUMENT, false); }

	private static byte[] zipDocx(String document, boolean macro) throws Exception {
		try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bytes)) {
			entry(zip, "[Content_Types].xml", CONTENT_TYPES);
			entry(zip, "_rels/.rels", ROOT_RELS);
			entry(zip, "word/document.xml", document);
			if (macro) entry(zip, "word/vbaProject.bin", "macro");
			zip.finish();
			return bytes.toByteArray();
		}
	}

	private static byte[] zipDocxWithLargePart(int expandedBytes) throws Exception {
		try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(bytes)) {
			entry(zip, "[Content_Types].xml", CONTENT_TYPES);
			entry(zip, "_rels/.rels", ROOT_RELS);
			entry(zip, "word/document.xml", DOCUMENT);
			zip.putNextEntry(new ZipEntry("custom/expanded-data.xml"));
			zip.write(new byte[expandedBytes]);
			zip.closeEntry();
			zip.finish();
			return bytes.toByteArray();
		}
	}

	private static void entry(ZipOutputStream zip, String name, String content) throws Exception {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content.getBytes(StandardCharsets.UTF_8));
		zip.closeEntry();
	}

	private static void assertInvalid(MockMultipartFile file) {
		assertThatThrownBy(() -> validator().validate(file)).isInstanceOf(ApiException.class)
				.satisfies(error -> assertThat(((ApiException) error).code()).isEqualTo(ErrorCodes.INVALID_RESUME_FILE));
	}
}
