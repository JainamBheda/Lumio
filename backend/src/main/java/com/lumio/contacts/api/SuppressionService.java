package com.lumio.contacts.api;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.common.events.AddressSuppressed;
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
	private final ApplicationEventPublisher events;

	public SuppressionService(ContactStore store, ApplicationEventPublisher events) {
		this.store = store;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public boolean suppressed(String email) {
		return email != null && !email.isBlank() && store.suppressed(EmailHash.of(email));
	}

	/** Suppresses an address by its hash; returns how many discovered contacts were deleted. */
	@Transactional
	public int suppressHash(String emailHash, Reason reason) {
		return suppressHash(emailHash, reason, false);
	}

	/**
	 * Suppresses an address by its hash. Other modules hear of it in the same transaction ({@link AddressSuppressed}):
	 * unsent drafts stop using the address, and with {@code erase} every copy of it is removed.
	 */
	@Transactional
	public int suppressHash(String emailHash, Reason reason, boolean erase) {
		if (!EmailHash.valid(emailHash)) throw new IllegalArgumentException("Not an address hash");
		store.suppress(emailHash, reason.name());
		int deleted = store.deleteByHash(emailHash);
		events.publishEvent(new AddressSuppressed(emailHash, erase));
		return deleted;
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
