package com.jobhunt.drafting.retention;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs {@link DraftEditRetention} five minutes after startup (after contact retention), then every 24 hours. Only
 * {@link DraftRetentionConfig} creates it.
 */
class DraftRetentionScheduler {

	private static final Logger log = LoggerFactory.getLogger(DraftRetentionScheduler.class);

	private final DraftEditRetention retention;

	DraftRetentionScheduler(DraftEditRetention retention) {
		this.retention = retention;
	}

	@Scheduled(initialDelay = 5, fixedDelay = 24 * 60, timeUnit = TimeUnit.MINUTES)
	void purge() {
		try {
			retention.purge();
		}
		catch (RuntimeException ex) {
			log.warn("Draft retention failed; it is retried in 24 hours or at the next start", ex);
		}
	}

}
