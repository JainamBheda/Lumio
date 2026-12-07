package com.lumio.contacts.api;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.common.events.ContactAddressRemoved;
import com.lumio.common.privacy.EmailHash;
import com.lumio.contacts.infrastructure.ContactStore;

/**
 * Addresses Lumio must never offer or email again, shared by every candidate. Only the SHA-256 of an address is kept,
 * so the list itself holds no addresses. Suppressing also deletes the address from discovered contacts.
 */
@Service
public class SuppressionService {

	/** Why an address is suppressed. Bounces and complaints arrive with sending (phase 5). */
	public enum Reason {
		OPTED_OUT, BOUNCED, COMPLAINT, REMOVAL
	}

	private final ContactStore store;

	public SuppressionService(ContactStore store) {
		this.store = store;
	}

	@Transactional(readOnly = true)
	public boolean suppressed(String email) {
		return email != null && !email.isBlank() && store.suppressed(EmailHash.of(email));
	}

	/** Suppresses an address by its hash; returns how many discovered contacts were deleted. */
	@Transactional
	public int suppressHash(String emailHash, Reason reason) {
		if (!EmailHash.valid(emailHash)) throw new IllegalArgumentException("Not an address hash");
		store.suppress(emailHash, reason.name());
		return store.deleteByHash(emailHash);
	}

	@Transactional
	public int suppress(String email, Reason reason) {
		return suppressHash(EmailHash.of(email), reason);
	}

	/** An operator removed a reported contact: never find its address again. */
	@EventListener
	@Transactional
	public void on(ContactAddressRemoved event) {
		suppressHash(event.emailHash(), Reason.REMOVAL);
	}
}
