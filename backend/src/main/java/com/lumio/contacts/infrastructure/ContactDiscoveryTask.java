package com.lumio.contacts.infrastructure;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.lumio.common.error.ApiException;
import com.lumio.common.tasks.TaskHandler;
import com.lumio.contacts.api.ContactDiscoveryService;

/** Finds a published contact for one listing in the background. Two listings of one employer never read its site twice. */
@Component
public class ContactDiscoveryTask implements TaskHandler {

	private final ContactDiscoveryService discovery;

	public ContactDiscoveryTask(ContactDiscoveryService discovery) {
		this.discovery = discovery;
	}

	@Override
	public String kind() {
		return ContactDiscoveryService.TASK;
	}

	@Override
	public void handle(Map<String, String> payload) {
		try {
			var trigger = "PREFETCH".equals(payload.get("trigger")) ? ContactDiscoveryService.Trigger.PREFETCH
					: ContactDiscoveryService.Trigger.TASK;
			discovery.discover(UUID.fromString(payload.get("job")), trigger);
		}
		catch (ApiException exception) {
			// The listing is gone: nothing to retry.
			if (exception.status() != 404) throw exception;
		}
	}

	@Override
	public Duration lease() {
		return Duration.ofMinutes(3);
	}
}
