package com.jobhunt.pipeline.run;

import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/** Keeps Runs for 90 days (AD-22). The scheduler calls {@link #purge()} daily. */
@Component
class RunRetention {

	static final Duration KEEP = Duration.ofDays(90);

	private static final Logger log = LoggerFactory.getLogger(RunRetention.class);

	private final RunStore store;

	private final Clock clock;

	RunRetention(RunStore store, Clock clock) {
		this.store = store;
		this.clock = clock;
	}

	/** Deletes finished Runs started more than 90 days ago, with their source and step rows. */
	int purge() {
		int deleted = store.deleteFinishedStartedBefore(clock.instant().minus(KEEP));
		log.info("Run retention: deleted {} Run(s) older than {} days", deleted, KEEP.toDays());
		return deleted;
	}

}
