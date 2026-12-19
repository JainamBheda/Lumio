package com.lumio.outreach.infrastructure;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.lumio.common.tasks.TaskHandler;
import com.lumio.outreach.api.DraftBatchService;

/** Prepares one styled email in the background: address, text, credit. */
@Component
public class OutreachDraftTask implements TaskHandler {

	private final DraftBatchService drafts;

	public OutreachDraftTask(DraftBatchService drafts) {
		this.drafts = drafts;
	}

	@Override
	public String kind() {
		return DraftBatchService.TASK;
	}

	@Override
	public void handle(Map<String, String> payload) {
		drafts.process(UUID.fromString(payload.get("draft")));
	}

	/** Model calls are slow; a few at a time keeps the provider's rate limits and the database pool comfortable. */
	@Override
	public int concurrency() {
		return 3;
	}

	/** The candidate is on Outreach, watching the email appear. */
	@Override
	public boolean interactive() {
		return true;
	}

	@Override
	public Duration lease() {
		return Duration.ofMinutes(4);
	}
}
