package com.lumio.outreach.api;

import java.time.Instant;
import java.util.UUID;

public final class OutreachResponses {

	private OutreachResponses() {
	}

	/** {@code notice} explains why a requested AI draft was replaced by a template; it is not stored. */
	public record Draft(UUID id, UUID jobId, String draftType, String subject, String content, String generator,
			int version, Instant createdAt, Instant updatedAt, String aiModel, String promptVersion, String notice) { }
}
