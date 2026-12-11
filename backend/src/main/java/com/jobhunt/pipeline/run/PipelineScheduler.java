package com.jobhunt.pipeline.run;

import java.time.Clock;
import java.time.LocalTime;
import java.util.concurrent.TimeUnit;

import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.platform.Ist;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Scheduled;

/**
 * The pipeline's schedules (AD-13, AD-22). Only {@link SchedulerConfig} creates it, when
 * {@code jobhunt.scheduler.enabled} is true ({@code local}).
 * <ul>
 * <li>05:30 IST: the morning cron, an early due-check.</li>
 * <li>Every quarter hour, and once about a minute after startup: the due-check, which starts a full Run when
 * {@link DueCheck} says one is due, catching up after the laptop slept through 05:30.</li>
 * <li>Two minutes after startup, then every 24 hours: Run retention.</li>
 * </ul>
 * The cron and the due-check share one rule, so they never start two Runs for one morning. The cron owns 05:30: the
 * quarter-hour due-check does nothing in that minute.
 */
class PipelineScheduler {

	private static final Logger log = LoggerFactory.getLogger(PipelineScheduler.class);

	private final RunExecutor runs;

	private final RunRetention retention;

	private final Clock clock;

	PipelineScheduler(RunExecutor runs, RunRetention retention, Clock clock) {
		this.runs = runs;
		this.retention = retention;
		this.clock = clock;
	}

	@Scheduled(cron = "0 30 5 * * *", zone = "Asia/Kolkata")
	void morningCron() {
		check(RunTrigger.CRON);
	}

	@Scheduled(cron = "0 */15 * * * *", zone = "Asia/Kolkata")
	void dueCheck() {
		LocalTime now = LocalTime.ofInstant(clock.instant(), Ist.ZONE);
		if (now.getHour() == 5 && now.getMinute() == 30) {
			return;
		}
		check(RunTrigger.DUE_CHECK);
	}

	@Scheduled(initialDelay = 1, timeUnit = TimeUnit.MINUTES)
	void dueCheckAfterStartup() {
		check(RunTrigger.DUE_CHECK);
	}

	@Scheduled(initialDelay = 2, fixedDelay = 24 * 60, timeUnit = TimeUnit.MINUTES)
	void retention() {
		try {
			retention.purge();
		}
		catch (RuntimeException ex) {
			log.warn("Run retention failed; it is retried in 24 hours or at the next start", ex);
		}
	}

	private void check(RunTrigger trigger) {
		try {
			runs.startFullIfDue(trigger).ifPresent(id -> log.info("{} started full Run {}", trigger, id));
		}
		catch (RuntimeException ex) {
			log.warn("{} could not check for a due Run; the next check tries again", trigger, ex);
		}
	}

}
