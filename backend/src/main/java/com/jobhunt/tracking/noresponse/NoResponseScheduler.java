package com.jobhunt.tracking.noresponse;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs {@link NoResponseJob} two minutes after startup, then hourly: a laptop that slept catches up within an hour of
 * waking, and each run is idempotent, so running often never moves anything twice. Only {@link NoResponseConfig}
 * creates it.
 */
class NoResponseScheduler {

	private static final Logger log = LoggerFactory.getLogger(NoResponseScheduler.class);

	private final NoResponseJob job;

	NoResponseScheduler(NoResponseJob job) {
		this.job = job;
	}

	@Scheduled(initialDelay = 2, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
	void run() {
		try {
			job.run();
		}
		catch (RuntimeException ex) {
			log.warn("No-response job failed; it is retried in an hour or at the next start", ex);
		}
	}

}
