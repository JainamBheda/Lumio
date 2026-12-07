package com.lumio.contacts.domain;

/** Where an address was published. Every source is the employer itself or the Lumio team; nothing is guessed. */
public enum ContactSource {
	/** The text of the job posting. */
	JOB_POSTING,
	/** A page on the employer's own website. */
	COMPANY_SITE,
	/** Recorded by an operator who checked the linked public source. */
	OPERATOR
}
