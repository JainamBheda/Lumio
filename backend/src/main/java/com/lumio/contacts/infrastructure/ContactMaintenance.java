package com.lumio.contacts.infrastructure;

import java.time.Duration;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes what contact discovery no longer needs: run traces after 90 days, opt-out link requests after a day, mail
 * domain checks after 30 days, site contacts not seen again for 180 days, and contacts from a closed listing 90
 * days after it was last read. The suppression list is never purged.
 */
@Component
public class ContactMaintenance {

	private final ContactStore store;

	public ContactMaintenance(ContactStore store) {
		this.store = store;
	}

	@Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT1H")
	public void purge() {
		store.purge(Duration.ofDays(90), Duration.ofDays(180), Duration.ofDays(90));
	}
}
