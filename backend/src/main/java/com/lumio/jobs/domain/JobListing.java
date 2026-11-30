package com.lumio.jobs.domain;

import java.time.Instant;

public record JobListing(String externalId, String title, String location, String workMode,
		String employmentType, String description, String applyUrl, String sourceUrl, Instant publishedAt) { }
