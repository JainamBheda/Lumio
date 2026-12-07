package com.lumio.contacts.api;

import java.time.Duration;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.common.privacy.EmailHash;
import com.lumio.contacts.domain.EmailRules;
import com.lumio.contacts.domain.MailDomainChecker;
import com.lumio.contacts.infrastructure.ContactStore;

/**
 * Checks an address a candidate typed in before a draft uses it: valid, not a no-reply or privacy mailbox, not a
 * throwaway domain, a domain that takes mail, and not opted out. Nothing is sent to the mailbox.
 */
@Service
public class AddressCheckService {

	private static final Duration MAIL_DOMAIN_FRESH = Duration.ofDays(7);

	public enum Problem {
		INVALID, NOT_FOR_HIRING, DISPOSABLE, NO_MAIL, SUPPRESSED
	}

	/** The cleaned address and its hash, or the reason it can't be used. */
	public record Checked(String email, String hash, Problem problem) {
		public boolean usable() {
			return problem == null;
		}
	}

	private final ContactStore store;
	private final MailDomainChecker mail;

	public AddressCheckService(ContactStore store, MailDomainChecker mail) {
		this.store = store;
		this.mail = mail;
	}

	@Transactional
	public Checked check(String raw) {
		Optional<String> clean = EmailRules.normalize(raw);
		if (clean.isEmpty()) return new Checked(null, null, Problem.INVALID);
		String email = clean.get();
		String hash = EmailHash.of(email);
		if (store.suppressed(hash)) return new Checked(email, hash, Problem.SUPPRESSED);
		if (EmailRules.mailbox(email) == EmailRules.Mailbox.EXCLUDED) return new Checked(email, hash, Problem.NOT_FOR_HIRING);
		String domain = EmailRules.domain(email);
		if (EmailRules.disposable(domain)) return new Checked(email, hash, Problem.DISPOSABLE);
		Boolean accepts = store.mailDomain(domain, MAIL_DOMAIN_FRESH).map(ContactStore.MailDomain::acceptsMail)
				.orElseGet(() -> {
					Boolean answer = mail.acceptsMail(domain);
					store.saveMailDomain(domain, answer, false);
					return answer;
				});
		if (Boolean.FALSE.equals(accepts)) return new Checked(email, hash, Problem.NO_MAIL);
		return new Checked(email, hash, null);
	}

	/** Whether an address may still be written to (it hasn't opted out or been removed). */
	@Transactional(readOnly = true)
	public boolean suppressed(String emailHash) {
		return emailHash != null && store.suppressed(emailHash);
	}
}
