package com.lumio.jobs.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.lumio.jobs.api.BoardCrawlService;

/**
 * Asks every hour, and soon after startup, whether the regular board search is due. The last run is read from the
 * database, so a backend that isn't always on still searches once a week, and several instances start one run.
 */
@Component
public class BoardCrawlSchedule {

	private static final Logger log = LoggerFactory.getLogger(BoardCrawlSchedule.class);

	private final BoardCrawlService crawl;

	public BoardCrawlSchedule(BoardCrawlService crawl) {
		this.crawl = crawl;
	}

	@Scheduled(fixedDelayString = "${lumio.jobs.board-crawl.schedule-poll-ms:3600000}",
			initialDelayString = "${lumio.jobs.board-crawl.schedule-initial-delay-ms:120000}")
	public void poll() {
		try {
			crawl.startIfDue();
		}
		catch (RuntimeException exception) {
			// The next poll tries again; one failure must not end the schedule.
			log.warn("Regular board search could not be queued ({})", exception.getClass().getName());
		}
	}
}
