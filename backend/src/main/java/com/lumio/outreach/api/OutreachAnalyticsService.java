package com.lumio.outreach.api;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lumio.outreach.infrastructure.DraftStore;

/** Draft totals for the candidate's own workspace figures. */
@Service
public class OutreachAnalyticsService {

	private final DraftStore drafts;

	public OutreachAnalyticsService(DraftStore drafts) {
		this.drafts = drafts;
	}

	@Transactional(readOnly = true)
	public long count(UUID user) {
		return drafts.count(user);
	}
}
