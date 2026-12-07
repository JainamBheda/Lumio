package com.lumio.jobs.infrastructure;

import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.lumio.common.tasks.TaskHandler;
import com.lumio.jobs.api.MatchRefreshService;

/** Refreshes one candidate's matches after their facts change or a job sync adds listings. */
@Component
public class MatchRefreshTask implements TaskHandler {

	private final MatchRefreshService refresh;

	public MatchRefreshTask(MatchRefreshService refresh) {
		this.refresh = refresh;
	}

	@Override
	public String kind() {
		return MatchRefreshService.REFRESH;
	}

	@Override
	public void handle(Map<String, String> payload) {
		refresh.ensureFresh(UUID.fromString(payload.get("user")), "sync".equals(payload.get("reason")));
	}

	@Override
	public int concurrency() {
		return 2;
	}
}
