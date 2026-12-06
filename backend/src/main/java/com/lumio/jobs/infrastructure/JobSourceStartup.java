package com.lumio.jobs.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.lumio.jobs.api.JobSourceOperationsService;

/**
 * Prepares job sources when the application starts, so candidates get listings without anyone opening Admin:
 * adds the verified registry boards that are missing and applies the operator's provider approvals. The
 * scheduler then syncs every approved source that has never synced on its first poll. Nothing here fetches
 * from a provider, and a failure is logged without stopping the application.
 */
@Component
public class JobSourceStartup {

	private static final Logger log = LoggerFactory.getLogger(JobSourceStartup.class);
	private static final String ACTOR = "system:startup";

	private final JobSourceOperationsService operations;
	private final boolean importRegistry;

	public JobSourceStartup(JobSourceOperationsService operations,
			@Value("${lumio.jobs.import-registry-on-startup:true}") boolean importRegistry) {
		this.operations = operations;
		this.importRegistry = importRegistry;
	}

	@EventListener(ApplicationReadyEvent.class)
	public void prepare() {
		if (importRegistry) {
			try {
				var result = operations.importRegistry(ACTOR);
				log.info("Job source registry checked (added={}, alreadyPresentOrUnverified={})", result.added(),
						result.skipped());
			}
			catch (RuntimeException exception) {
				log.warn("Job source registry import failed ({})", exception.getClass().getName());
			}
		}
		try {
			int approved = operations.applyProviderApprovals();
			if (operations.approvedProviders().isEmpty()) {
				log.info("No provider is approved through LUMIO_JOB_APPROVED_PROVIDERS; only sources approved in Admin sync");
			}
			else {
				log.info("Provider approvals applied (providers={}, newlyApproved={})", operations.approvedProviders(),
						approved);
			}
		}
		catch (RuntimeException exception) {
			log.warn("Provider approvals could not be applied ({})", exception.getClass().getName());
		}
	}
}
