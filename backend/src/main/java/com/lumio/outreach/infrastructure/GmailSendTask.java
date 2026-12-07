package com.lumio.outreach.infrastructure;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.lumio.common.tasks.TaskHandler;
import com.lumio.outreach.api.EmailSendService;

/** Works one candidate's send queue: at most one email per run. Keyed by account, so a queue never runs twice at once. */
@Component
public class GmailSendTask implements TaskHandler {

	private final EmailSendService sends;

	public GmailSendTask(EmailSendService sends) {
		this.sends = sends;
	}

	@Override
	public String kind() {
		return EmailSendService.TASK;
	}

	@Override
	public void handle(Map<String, String> payload) {
		sends.run(UUID.fromString(payload.get("user")));
	}

	@Override
	public int concurrency() {
		return 2;
	}

	/** A token refresh and one send take well under a minute; the lease leaves room so no second run starts early. */
	@Override
	public Duration lease() {
		return Duration.ofMinutes(3);
	}
}
