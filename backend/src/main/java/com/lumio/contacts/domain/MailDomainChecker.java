package com.lumio.contacts.domain;

/**
 * Whether a domain can receive mail: it has MX records, or no MX records but an address record (RFC 5321). A null
 * MX record ("0 .", RFC 7505) or a domain that doesn't exist means no. Nothing is sent to any mailbox.
 */
public interface MailDomainChecker {

	/** True or false, or null when the lookup failed and the answer is unknown. */
	Boolean acceptsMail(String domain);
}
