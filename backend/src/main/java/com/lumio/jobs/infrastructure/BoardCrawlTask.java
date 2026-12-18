package com.lumio.jobs.infrastructure;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.lumio.common.tasks.TaskHandler;
import com.lumio.jobs.api.BoardCrawlService;

/** Runs one board search, started by an operator or the weekly schedule. One at a time; a run reads boards slowly, so its lease is long. */
@Component
public class BoardCrawlTask implements TaskHandler {

	private final BoardCrawlService crawl;

	public BoardCrawlTask(BoardCrawlService crawl) {
		this.crawl = crawl;
	}

	@Override
	public String kind() {
		return BoardCrawlService.TASK;
	}

	@Override
	public void handle(Map<String, String> payload) {
		crawl.execute(UUID.fromString(payload.get("run")));
	}

	@Override
	public int concurrency() {
		return 1;
	}

	@Override
	public Duration lease() {
		return Duration.ofHours(2);
	}
}
