package com.lumio.jobs.domain;

import java.time.Instant;

/**
 * One provider posting. {@code compensation} is set only when the provider publishes it.
 * {@code company} is the employer named by a job feed; company boards leave it null
 * because the board belongs to one employer. {@code expiresAt} is set only when the
 * source states when the posting closes.
 */
public record JobListing(String externalId, String title, String location, String workMode,
		String employmentType, String description, String applyUrl, String sourceUrl, Instant publishedAt,
		String compensation, String company, Instant expiresAt) {

	public JobListing(String externalId, String title, String location, String workMode, String employmentType,
			String description, String applyUrl, String sourceUrl, Instant publishedAt, String compensation,
			String company) {
		this(externalId, title, location, workMode, employmentType, description, applyUrl, sourceUrl, publishedAt,
				compensation, company, null);
	}

	public JobListing(String externalId, String title, String location, String workMode, String employmentType,
			String description, String applyUrl, String sourceUrl, Instant publishedAt, String compensation) {
		this(externalId, title, location, workMode, employmentType, description, applyUrl, sourceUrl, publishedAt,
				compensation, null, null);
	}
}
