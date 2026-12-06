package com.lumio.jobs.domain;

/**
 * Where a source's listings come from. Company boards (Greenhouse, Lever, Ashby)
 * belong to one employer; job feeds (Jobicy, Remote OK) list many employers and
 * must be credited with a link back on every listing. A careers page is one
 * employer's own site, read through its schema.org JobPosting data.
 */
public enum JobSourceType {
	GREENHOUSE, LEVER, ASHBY, JOBICY, REMOTE_OK, CAREERS_PAGE, USER_SUBMITTED;

	/** Feeds name the employer on each listing; the source's own company is the feed operator. */
	public boolean feed() {
		return this == JOBICY || this == REMOTE_OK;
	}
}
