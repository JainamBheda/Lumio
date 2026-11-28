package com.lumio.resume.domain;

public class ResumeExtractionException extends Exception {
	private final ResumeExtractionStatus status;
	private final String safeCode;

	public ResumeExtractionException(ResumeExtractionStatus status, String safeCode) {
		super(safeCode);
		this.status = status;
		this.safeCode = safeCode;
	}

	public ResumeExtractionException(ResumeExtractionStatus status, String safeCode, Throwable cause) {
		super(safeCode, cause);
		this.status = status;
		this.safeCode = safeCode;
	}

	public ResumeExtractionStatus status() { return status; }
	public String safeCode() { return safeCode; }
}
