package com.lumio.jobs.domain;

/**
 * Where a source's listings come from. Company boards (Greenhouse, Lever, Ashby, SmartRecruiters, Workable,
 * Recruitee, Personio, Workday) belong to one employer; job feeds (Jobicy, Remote OK, Adzuna, Jooble) list many
 * employers and must be credited with a link back on every listing. A careers page is one employer's own site,
 * read through its schema.org JobPosting data.
 */
public enum JobSourceType {
	GREENHOUSE, LEVER, ASHBY, SMARTRECRUITERS, WORKABLE, RECRUITEE, PERSONIO, WORKDAY, JOBICY, REMOTE_OK, ADZUNA, JOOBLE,
	CAREERS_PAGE, USER_SUBMITTED;

	/** Feeds name the employer on each listing; the source's own company is the feed operator. */
	public boolean feed() {
		return this == JOBICY || this == REMOTE_OK || this == ADZUNA || this == JOOBLE;
	}

	/** Applicant tracking systems whose boards the Common Crawl search can find. */
	public boolean discoverable() {
		return switch (this) {
			case GREENHOUSE, LEVER, ASHBY, SMARTRECRUITERS, WORKABLE, RECRUITEE, PERSONIO, WORKDAY -> true;
			default -> false;
		};
	}
}
