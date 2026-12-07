package com.lumio.jobs.infrastructure;

import java.util.Map;

import org.springframework.stereotype.Component;

import com.lumio.common.tasks.TaskHandler;
import com.lumio.jobs.api.MatchRefreshService;

/** After job syncs change listings, queues a refresh for each candidate who opened Apply Jobs recently. */
@Component
public class MatchFanoutTask implements TaskHandler {

	private final MatchRefreshService refresh;

	public MatchFanoutTask(MatchRefreshService refresh) {
		this.refresh = refresh;
	}

	@Override
	public String kind() {
		return MatchRefreshService.FANOUT;
	}

	@Override
	public void handle(Map<String, String> payload) {
		refresh.fanOut();
	}

	@Override
	public int concurrency() {
		return 1;
	}
}
