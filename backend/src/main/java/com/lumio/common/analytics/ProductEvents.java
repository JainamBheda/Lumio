package com.lumio.common.analytics;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Privacy-conscious product analytics: which of a fixed set of things happened,
 * for which account, and when. There is deliberately nowhere to put content.
 */
@Component
public class ProductEvents {

	public enum Name {
		ONBOARDING_COMPLETED, RESUME_PARSED, RESUME_PARSE_FAILED, JOB_SEARCH, JOB_SAVED, APPLICATION_CREATED,
		DRAFT_CREATED, FEEDBACK_SENT, JOB_REPORTED, CONTACT_REPORTED
	}

	private static final Duration RETENTION = Duration.ofDays(180);
	private static final Logger log = LoggerFactory.getLogger(ProductEvents.class);

	private final JdbcTemplate jdbc;

	public ProductEvents(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** Recorded after the surrounding change commits. Analytics never fails a request. */
	public void record(UUID userId, Name name) {
		Runnable write = () -> {
			try {
				jdbc.update("INSERT INTO product_events(user_id,name,created_at) VALUES (?,?,?)", userId, name.name(),
						Timestamp.from(Instant.now()));
			}
			catch (RuntimeException exception) {
				log.warn("Product event not recorded (type={})", exception.getClass().getSimpleName());
			}
		};
		if (TransactionSynchronizationManager.isSynchronizationActive()
				&& !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					write.run();
				}
			});
		}
		else if (!TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
			write.run();
		}
	}

	@Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT1H")
	public void purgeOld() {
		jdbc.update("DELETE FROM product_events WHERE created_at < ?", Timestamp.from(Instant.now().minus(RETENTION)));
	}
}
