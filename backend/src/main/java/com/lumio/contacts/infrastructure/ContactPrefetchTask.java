package com.lumio.contacts.infrastructure;

import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.lumio.common.tasks.TaskHandler;
import com.lumio.contacts.api.ContactPrefetchService;

/** Queues the background contact searches for one candidate's best matches. */
@Component
public class ContactPrefetchTask implements TaskHandler {

	private final ContactPrefetchService prefetch;

	public ContactPrefetchTask(ContactPrefetchService prefetch) {
		this.prefetch = prefetch;
	}

	@Override
	public String kind() {
		return ContactPrefetchService.TASK;
	}

	@Override
	public void handle(Map<String, String> payload) {
		prefetch.prefetch(UUID.fromString(payload.get("user")));
	}

	@Override
	public int concurrency() {
		return 1;
	}
}
