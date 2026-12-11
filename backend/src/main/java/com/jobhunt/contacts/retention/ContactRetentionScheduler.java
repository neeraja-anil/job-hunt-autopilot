package com.jobhunt.contacts.retention;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs {@link ContactRetention} three minutes after startup, then every 24 hours, like Run retention. Only
 * {@link ContactRetentionConfig} creates it.
 */
class ContactRetentionScheduler {

	private static final Logger log = LoggerFactory.getLogger(ContactRetentionScheduler.class);

	private final ContactRetention retention;

	ContactRetentionScheduler(ContactRetention retention) {
		this.retention = retention;
	}

	@Scheduled(initialDelay = 3, fixedDelay = 24 * 60, timeUnit = TimeUnit.MINUTES)
	void purge() {
		try {
			retention.purge();
		}
		catch (RuntimeException ex) {
			log.warn("Contact retention failed; it is retried in 24 hours or at the next start", ex);
		}
	}

}
