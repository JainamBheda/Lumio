package com.lumio.resume.domain;

public interface ResumeDocumentExtractor {
	boolean supports(String extension);
	String extract(byte[] document, int maxPages, int maxCharacters) throws ResumeExtractionException;
}
