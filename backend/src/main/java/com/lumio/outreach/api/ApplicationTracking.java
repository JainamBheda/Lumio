package com.lumio.outreach.api;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.lumio.applications.api.ApplicationService;

/**
 * Adds a sent application email to the candidate's tracker. Runs after the send is recorded and never fails it: an email
 * that went out must not look unsent because the tracker had a problem.
 */
@Component
class ApplicationTracking {

	private static final Logger log = LoggerFactory.getLogger(ApplicationTracking.class);

	private final ApplicationService applications;

	ApplicationTracking(ApplicationService applications) {
		this.applications = applications;
	}

	void emailSent(UUID owner, UUID jobId) {
		try {
			applications.recordEmailSent(owner, jobId);
		}
		catch (RuntimeException exception) {
			log.error("A sent email could not be added to the tracker ({})", exception.getClass().getName());
		}
	}
}
