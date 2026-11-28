package com.lumio.resume.domain;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.http.HttpStatus;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.lumio.common.error.ApiException;
import com.lumio.common.error.ErrorCodes;
import com.lumio.resume.domain.ResumeMalwareScanner.ScanResult;

/** Validates the supplied name, declared MIME, file signature, and document structure. */
public final class ResumeFileValidator {
	public static final String PDF_MIME = "application/pdf";
	public static final String DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
	private static final int MAX_ZIP_ENTRIES = 200;
	private static final long MAX_EXPANDED_BYTES = 25L * 1024 * 1024;
	private static final long MAX_ENTRY_BYTES = 8L * 1024 * 1024;
	private static final int MAX_REQUIRED_XML_BYTES = 1024 * 1024;
	private static final String WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
	private static final String CONTENT_TYPES_NS = "http://schemas.openxmlformats.org/package/2006/content-types";
	private static final String RELATIONSHIPS_NS = "http://schemas.openxmlformats.org/package/2006/relationships";
	private static final String OFFICE_DOCUMENT_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument";

	private final long maxFileBytes;
	private final ResumeMalwareScanner malwareScanner;

	public ResumeFileValidator(DataSize maxFileSize, ResumeMalwareScanner malwareScanner) {
		this.maxFileBytes = maxFileSize.toBytes();
		this.malwareScanner = malwareScanner;
	}

	public ValidatedResumeFile validate(MultipartFile file) {
		if (file == null || file.isEmpty() || file.getSize() <= 0) {
			throw invalidFile();
		}
		if (file.getSize() > maxFileBytes) {
			throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE.value(), ErrorCodes.FILE_TOO_LARGE,
					"File too large", "The selected file exceeds the maximum upload size.");
		}

		String filename = safeFilename(file.getOriginalFilename());
		int dot = filename.lastIndexOf('.');
		if (dot <= 0 || dot == filename.length() - 1) throw invalidFile();
		String extension = filename.substring(dot + 1).toLowerCase(Locale.ROOT);
		String expectedMime = switch (extension) {
			case "pdf" -> PDF_MIME;
			case "docx" -> DOCX_MIME;
			default -> throw invalidFile();
		};
		String declaredMime = file.getContentType();
		if (declaredMime == null || !declaredMime.split(";", 2)[0].strip().equalsIgnoreCase(expectedMime)) {
			throw invalidFile();
		}

		byte[] bytes;
		try {
			bytes = file.getBytes();
			if (bytes.length == 0 || bytes.length > maxFileBytes) throw invalidFile();
			if (extension.equals("pdf")) validatePdf(bytes);
			else validateDocx(bytes);
		} catch (ApiException exception) {
			throw exception;
		} catch (IOException | RuntimeException exception) {
			throw invalidFile();
		}
		ScanResult scanResult;
		try {
			scanResult = malwareScanner.scan(bytes);
		} catch (RuntimeException exception) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodes.RESUME_STORAGE_UNAVAILABLE,
					"Resume validation unavailable", "The resume could not be checked. Please try again.");
		}
		if (scanResult == ScanResult.INFECTED) throw invalidFile();
		MalwareScanStatus scanStatus = scanResult == ScanResult.CLEAN
				? MalwareScanStatus.CLEAN : MalwareScanStatus.NOT_CONFIGURED;
		return new ValidatedResumeFile(bytes, filename, extension, expectedMime, bytes.length, scanStatus);
	}

	private static void validatePdf(byte[] bytes) throws IOException {
		if (bytes.length < 8 || bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D'
				|| bytes[3] != 'F' || bytes[4] != '-') throw invalidFile();
		try (PDDocument document = Loader.loadPDF(bytes)) {
			if (document.getNumberOfPages() < 1) throw invalidFile();
		} catch (org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException encrypted) {
			// Keep encrypted but structurally signed PDFs so extraction can persist MANUAL_REVIEW.
		}
	}

	private static void validateDocx(byte[] bytes) throws IOException {
		if (bytes.length < 22 || bytes[0] != 'P' || bytes[1] != 'K' || !hasEndOfCentralDirectory(bytes)) {
			throw invalidFile();
		}
		Set<String> names = new HashSet<>();
		Map<String, byte[]> required = new HashMap<>();
		long expanded = 0;
		int entries = 0;
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				if (++entries > MAX_ZIP_ENTRIES) throw invalidFile();
				String name = entry.getName();
				if (!safeZipName(name) || !names.add(name)) throw invalidFile();
				if (entry.isDirectory()) continue;
				String lower = name.toLowerCase(Locale.ROOT);
				if (lower.contains("vbaproject") || lower.startsWith("word/embeddings/") || lower.endsWith(".bin")) {
					throw invalidFile();
				}
				boolean requiredPart = name.equals("[Content_Types].xml")
						|| name.equals("_rels/.rels") || name.equals("word/document.xml");
				ByteArrayOutputStream part = requiredPart ? new ByteArrayOutputStream() : null;
				long entryBytes = 0;
				byte[] buffer = new byte[8192];
				int count;
				while ((count = zip.read(buffer)) != -1) {
					entryBytes += count;
					expanded += count;
					if (entryBytes > MAX_ENTRY_BYTES || expanded > MAX_EXPANDED_BYTES) throw invalidFile();
					if (requiredPart) {
						if (entryBytes > MAX_REQUIRED_XML_BYTES) throw invalidFile();
						part.write(buffer, 0, count);
					}
				}
				if (requiredPart) required.put(name, part.toByteArray());
				zip.closeEntry();
			}
		}
		if (entries < 3 || expanded / Math.max(1, bytes.length) > 100
				|| !required.keySet().containsAll(Set.of("[Content_Types].xml", "_rels/.rels", "word/document.xml"))) {
			throw invalidFile();
		}
		validateDocxXml(required);
	}

	private static boolean hasEndOfCentralDirectory(byte[] bytes) {
		int start = Math.max(0, bytes.length - 65_557);
		for (int index = bytes.length - 22; index >= start; index--) {
			if (bytes[index] == 'P' && bytes[index + 1] == 'K' && bytes[index + 2] == 5 && bytes[index + 3] == 6) {
				int commentLength = (bytes[index + 20] & 0xff) | ((bytes[index + 21] & 0xff) << 8);
				if (index + 22 + commentLength == bytes.length) return true;
			}
		}
		return false;
	}

	private static void validateDocxXml(Map<String, byte[]> parts) {
		try {
			Document types = parseXml(parts.get("[Content_Types].xml"));
			Element typesRoot = types.getDocumentElement();
			if (!CONTENT_TYPES_NS.equals(typesRoot.getNamespaceURI()) || !"Types".equals(typesRoot.getLocalName())) {
				throw invalidFile();
			}
			boolean mainPartDeclared = false;
			for (int i = 0; i < typesRoot.getChildNodes().getLength(); i++) {
				if (typesRoot.getChildNodes().item(i) instanceof Element element
						&& "Override".equals(element.getLocalName())
						&& "/word/document.xml".equals(element.getAttribute("PartName"))
						&& "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"
								.equals(element.getAttribute("ContentType"))) mainPartDeclared = true;
			}
			Document rels = parseXml(parts.get("_rels/.rels"));
			Element relRoot = rels.getDocumentElement();
			if (!RELATIONSHIPS_NS.equals(relRoot.getNamespaceURI()) || !"Relationships".equals(relRoot.getLocalName())) {
				throw invalidFile();
			}
			boolean mainPartRelated = false;
			for (int i = 0; i < relRoot.getChildNodes().getLength(); i++) {
				if (relRoot.getChildNodes().item(i) instanceof Element element
						&& OFFICE_DOCUMENT_REL.equals(element.getAttribute("Type"))
						&& "word/document.xml".equals(element.getAttribute("Target"))
						&& !"External".equals(element.getAttribute("TargetMode"))) mainPartRelated = true;
			}
			Document doc = parseXml(parts.get("word/document.xml"));
			Element root = doc.getDocumentElement();
			if (!mainPartDeclared || !mainPartRelated || !WORD_NS.equals(root.getNamespaceURI())
					|| !"document".equals(root.getLocalName())) throw invalidFile();
		} catch (ApiException exception) {
			throw exception;
		} catch (Exception exception) {
			throw invalidFile();
		}
	}

	private static Document parseXml(byte[] content) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		factory.setXIncludeAware(false);
		factory.setExpandEntityReferences(false);
		factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
		factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
		var builder = factory.newDocumentBuilder();
		builder.setErrorHandler(new DefaultHandler() {
			@Override public void error(SAXParseException exception) throws SAXException { throw exception; }
			@Override public void fatalError(SAXParseException exception) throws SAXException { throw exception; }
		});
		return builder.parse(new ByteArrayInputStream(content));
	}

	private static boolean safeZipName(String name) {
		if (name == null || name.isBlank() || name.startsWith("/") || name.contains("\\")) return false;
		for (String part : name.split("/")) if (part.equals("..") || part.equals(".")) return false;
		return true;
	}

	private static String safeFilename(String original) {
		if (original == null || original.isBlank()) throw invalidFile();
		String normalized = original.replace('\\', '/');
		String basename = normalized.substring(normalized.lastIndexOf('/') + 1).strip();
		basename = basename.replaceAll("[\\p{Cntrl}]", "_").replaceAll("[^\\p{L}\\p{N} ._()\\-]", "_");
		while (basename.startsWith(".")) basename = basename.substring(1);
		if (basename.isBlank() || basename.length() > 180) throw invalidFile();
		return basename;
	}

	private static ApiException invalidFile() {
		return new ApiException(HttpStatus.BAD_REQUEST.value(), ErrorCodes.INVALID_RESUME_FILE,
				"Invalid resume file", "Upload a valid, unencrypted PDF or DOCX resume.");
	}
}
