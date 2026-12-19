package com.lumio.outreach.api;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.lumio.outreach.infrastructure.DraftStore;

/**
 * Sends a changed draft to the candidate's open pages and returns it as they see it. A change to a follow-up also
 * changes what the email it follows up offers, so that one is sent too.
 */
@Component
class DraftPublisher {

	private final DraftStore store;
	private final DraftViews views;
	private final OutreachStream stream;

	DraftPublisher(DraftStore store, DraftViews views, OutreachStream stream) {
		this.store = store;
		this.views = views;
		this.stream = stream;
	}

	OutreachResponses.Draft publish(UUID id) {
		return publish(id, null);
	}

	/** {@code notice} replaces the stored one in this view only; null keeps it. */
	OutreachResponses.Draft publish(UUID id, String notice) {
		DraftStore.Row row = store.find(id).orElseThrow(EmailDraftService::notFound);
		OutreachResponses.Draft view = views.view(row, notice == null ? row.notice() : notice);
		stream.draft(row.userId(), view);
		publishFirst(row);
		return view;
	}

	/** Sends the email that {@code followUp} follows up, if it is a follow-up. */
	void publishFirst(DraftStore.Row followUp) {
		if (followUp.followUpTo() == null) return;
		store.find(followUp.followUpTo()).ifPresent(first -> stream.draft(first.userId(), views.view(first)));
	}
}
