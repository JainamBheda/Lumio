package com.lumio.alerts.infrastructure;

import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.lumio.alerts.api.JobAlertService;
import com.lumio.common.tasks.TaskHandler;

/** Prepares and sends one candidate's alert. Running it twice sends nothing twice: the first run moves the due time. */
@Component
public class JobAlertTask implements TaskHandler {

	private final JobAlertService alerts;

	public JobAlertTask(JobAlertService alerts) {
		this.alerts = alerts;
	}

	@Override
	public String kind() {
		return JobAlertService.TASK;
	}

	@Override
	public void handle(Map<String, String> payload) {
		alerts.send(UUID.fromString(payload.get("user")));
	}
}
