package com.lumio.contacts.domain;

import java.util.List;

/**
 * An outside address finder service, asked for an employer's published hiring addresses when the listing and the
 * employer's own pages gave none. Implementations are Spring beans in {@code contacts.infrastructure}; none is
 * built or enabled yet, and each one needs the founder's approval of its terms before it is added.
 *
 * <p>Lumio keeps a suggestion only when it is published: its {@code sourceUrl} must be a page on the employer's own
 * domain, and Lumio reads that page itself (robots.txt, polite spacing) and finds the address on it. Addresses a
 * provider built from name patterns or mailbox probing never pass that check, so they are never stored.
 */
public interface EmailFinder {

	/** A short, stable name for quotas and the admin trace, such as {@code example-finder}. */
	String name();

	/** Calls Lumio may make in a calendar month (UTC). Zero or less turns the provider off. */
	int monthlyQuota();

	/** Suggestions for the employer's domain. One call counts once against the quota, whatever it returns. */
	List<Lead> find(String domain, String companyName);

	/** A suggested address and the public page the provider says shows it. */
	record Lead(String email, String name, String role, String sourceUrl) { }
}
