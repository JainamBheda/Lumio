package com.lumio.jobs.domain;

import java.time.Instant;

/** One provider posting. {@code compensation} is set only when the provider publishes it. */
public record JobListing(String externalId, String title, String location, String workMode,
		String employmentType, String description, String applyUrl, String sourceUrl, Instant publishedAt,
		String compensation) { }
