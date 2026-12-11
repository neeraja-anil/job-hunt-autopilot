package com.jobhunt.tracking.retention;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs {@link ApplicationContactRetention} four minutes after startup, then every 24 hours, like the other retention
 * jobs. Only {@link ApplicationRetentionConfig} creates it.
 */
class ApplicationRetentionScheduler {

	private static final Logger log = LoggerFactory.getLogger(ApplicationRetentionScheduler.class);

	private final ApplicationContactRetention retention;

	ApplicationRetentionScheduler(ApplicationContactRetention retention) {
		this.retention = retention;
	}

	@Scheduled(initialDelay = 4, fixedDelay = 24 * 60, timeUnit = TimeUnit.MINUTES)
	void purge() {
		try {
			retention.purge();
		}
		catch (RuntimeException ex) {
			log.warn("Application contact retention failed; it is retried in 24 hours or at the next start", ex);
		}
	}

}
