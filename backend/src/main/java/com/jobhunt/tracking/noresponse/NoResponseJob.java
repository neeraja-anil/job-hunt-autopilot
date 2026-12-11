package com.jobhunt.tracking.noresponse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.tracking.ApplicationStatus;
import com.jobhunt.tracking.StatusActor;
import com.jobhunt.tracking.store.ApplicationRow;
import com.jobhunt.tracking.store.ApplicationStore;
import com.jobhunt.tracking.store.DraftSync;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The only automatic status change (AD-5, story 13): an application not removed whose latest history row is Applied,
 * Referral requested or Referred, and at least 21 days old by the platform clock, moves to No response with a
 * {@code SYSTEM} history row noted "No progress for 21 days". The user can still move it on.
 * <p>
 * Each run holds the job's own advisory lock ({@link NoResponseLock}) and does nothing when another holds it. Each
 * application is one transaction that locks its row ({@code FOR UPDATE SKIP LOCKED}) and checks the rule again, so a
 * run never moves anything twice and one being changed by the user right then is left for the next run. One that fails
 * is logged and skipped. It is not contact activity: the contact-retention clocks are not extended. The scheduler calls
 * {@link #run()} about two minutes after startup and then hourly, when {@code jobhunt.scheduler.enabled} is true.
 */
@Component
public class NoResponseJob {

	/** An application waiting this long with no progress moves to No response. */
	static final Duration WAIT = Duration.ofDays(21);

	/** The note on the history row the job writes. */
	public static final String NOTE = "No progress for 21 days";

	private static final Logger log = LoggerFactory.getLogger(NoResponseJob.class);

	private final ApplicationStore store;

	private final NoResponseLock lock;

	private final DraftSync draftSync;

	private final Clock clock;

	private final TransactionTemplate tx;

	NoResponseJob(ApplicationStore store, NoResponseLock lock, DraftSync draftSync, Clock clock,
			PlatformTransactionManager transactionManager) {
		this.store = store;
		this.lock = lock;
		this.draftSync = draftSync;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/**
	 * Moves every due application to No response.
	 * @return what the run did; {@link Outcome#ran()} is {@code false} when another run held the lock
	 */
	public Outcome run() {
		Optional<NoResponseLock.Held> held = lock.tryAcquire();
		if (held.isEmpty()) {
			log.info("No-response job: its lock is held by another run; nothing done");
			return new Outcome(false, 0, 0);
		}
		try (NoResponseLock.Held ignored = held.get()) {
			Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
			Instant cutoff = now.minus(WAIT);
			List<UUID> due = store.dueNoResponse(cutoff);
			int moved = 0;
			int failed = 0;
			for (UUID id : due) {
				try {
					if (Boolean.TRUE.equals(tx.execute(status -> moveIfDue(id, cutoff, now)))) {
						moved++;
					}
				}
				catch (RuntimeException ex) {
					failed++;
					log.warn("No-response job: moving application {} failed; skipped until the next run", id, ex);
				}
			}
			log.info("No-response job: moved {} application(s) with no progress for {} days to No response; {} failed",
					moved, WAIT.toDays(), failed);
			return new Outcome(true, moved, failed);
		}
	}

	private boolean moveIfDue(UUID id, Instant cutoff, Instant now) {
		Optional<ApplicationRow> row = store.lockIfDueForNoResponse(id, cutoff);
		if (row.isEmpty()) {
			return false;
		}
		store.changeStatus(id, ApplicationStatus.NO_RESPONSE, StatusActor.SYSTEM, NOTE, now);
		// No response frees the draft, as when the user moves it to a final status.
		draftSync.sync(row.get().draftId());
		// The run's one info line counts the moves; each one is at debug.
		log.debug("Application {}: {} -> NO_RESPONSE (SYSTEM, {})", id, row.get().status(), NOTE);
		return true;
	}

	/**
	 * One run of the job.
	 * @param ran {@code false} when another run held the lock, so nothing was looked at
	 * @param moved the applications moved to No response
	 * @param failed the applications whose move failed, retried at the next run
	 */
	public record Outcome(boolean ran, int moved, int failed) {
	}

}
