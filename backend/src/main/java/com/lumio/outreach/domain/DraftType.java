package com.lumio.outreach.domain;

public enum DraftType {
	EMAIL("job application email", 1800),
	COVER_LETTER("cover letter", 2500),
	REFERRAL_REQUEST("message asking for a referral", 1200),
	LINKEDIN_NOTE("LinkedIn connection note", 300),
	FOLLOW_UP("polite follow-up after applying", 1200);

	private final String description;
	private final int maxCharacters;

	DraftType(String description, int maxCharacters) {
		this.description = description;
		this.maxCharacters = maxCharacters;
	}

	public String description() {
		return description;
	}

	public int maxCharacters() {
		return maxCharacters;
	}
}
