package com.lumio.alerts.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.lumio.alerts.api.JobAlertService;

/**
 * Queues the alerts that are due and deletes old send records. The due time is in the database, so a backend that was
 * off in the morning sends once when it is back.
 */
@Component
public class JobAlertSchedule {

	private static final Logger log = LoggerFactory.getLogger(JobAlertSchedule.class);

	private final JobAlertService alerts;

	public JobAlertSchedule(JobAlertService alerts) {
		this.alerts = alerts;
	}

	@Scheduled(fixedDelayString = "${lumio.alerts.poll-ms:300000}",
			initialDelayString = "${lumio.alerts.initial-delay-ms:60000}")
	public void poll() {
		try {
			alerts.queueDue();
		}
		catch (RuntimeException exception) {
			// The next poll tries again; one failure must not end the schedule.
			log.warn("Job alerts could not be queued ({})", exception.getClass().getName());
		}
	}

	@Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT1H")
	public void cleanUp() {
		alerts.deleteOldItems();
	}
}
