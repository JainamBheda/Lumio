package com.lumio.jobs.domain;

/**
 * Where a source's listings come from. Company boards (Greenhouse, Lever, Ashby, SmartRecruiters, Workable,
 * Recruitee, Personio, Workday, Keka, Zoho Recruit, Oracle Recruiting) belong to one employer; job feeds (Jobicy, Remote OK, Adzuna, Jooble) list many
 * employers and must be credited with a link back on every listing. A careers page is one employer's own site,
 * read through its schema.org JobPosting data.
 */
public enum JobSourceType {
	GREENHOUSE, LEVER, ASHBY, SMARTRECRUITERS, WORKABLE, RECRUITEE, PERSONIO, WORKDAY, KEKA, ZOHO_RECRUIT, ORACLE,
	JOBICY, REMOTE_OK, ADZUNA, JOOBLE,
	CAREERS_PAGE, USER_SUBMITTED;

	/** Feeds name the employer on each listing; the source's own company is the feed operator. */
	public boolean feed() {
		return this == JOBICY || this == REMOTE_OK || this == ADZUNA || this == JOOBLE;
	}

	/** How a feed asks to be credited, beside a link to the listing on its site; null for an employer's own board. */
	public String credit() {
		return switch (this) {
			case JOBICY -> "via Jobicy";
			case REMOTE_OK -> "via Remote OK";
			case ADZUNA -> "Jobs by Adzuna";
			case JOOBLE -> "via Jooble";
			default -> null;
		};
	}

	/**
	 * Applicant tracking systems whose boards the Common Crawl search can find. Oracle addresses are random codes and
	 * its boards name no employer, so those are added only with a name someone checked.
	 */
	public boolean discoverable() {
		return switch (this) {
			case GREENHOUSE, LEVER, ASHBY, SMARTRECRUITERS, WORKABLE, RECRUITEE, PERSONIO, WORKDAY, KEKA, ZOHO_RECRUIT -> true;
			default -> false;
		};
	}

	/**
	 * How often a new source syncs unless an operator sets another interval. Boards that answer a whole sync in one
	 * request or a few pages are read every two hours, so new openings appear the same day. Platforms that need a
	 * request per opening, feeds and careers pages keep six hours.
	 */
	public int defaultIntervalSeconds() {
		return switch (this) {
			case GREENHOUSE, LEVER, ASHBY, WORKABLE, RECRUITEE, PERSONIO, KEKA -> 2 * 3600;
			default -> 6 * 3600;
		};
	}
}
