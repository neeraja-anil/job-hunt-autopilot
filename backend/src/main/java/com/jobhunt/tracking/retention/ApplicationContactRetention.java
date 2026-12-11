package com.jobhunt.tracking.retention;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.jobhunt.tracking.store.ApplicationStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Clears an application's hiring contact (name, role, email, phone) once its latest status change is more than 90
 * days old (the user's DPDP decision, 2026-11-04), and records {@code contact_removed_at}. Every other field, "not
 * found" included, is kept; removed applications are cleared too. The scheduler calls {@link #purge()} daily, when
 * {@code jobhunt.scheduler.enabled} is true. Each application is one transaction; one that fails is logged and
 * retried at the next purge.
 */
@Component
public class ApplicationContactRetention {

	/** Contact details are kept while the latest status change is at most this old. */
	static final Duration KEEP = Duration.ofDays(90);

	private static final Logger log = LoggerFactory.getLogger(ApplicationContactRetention.class);

	private final ApplicationStore store;

	private final Clock clock;

	private final TransactionTemplate tx;

	ApplicationContactRetention(ApplicationStore store, Clock clock, PlatformTransactionManager transactionManager) {
		this.store = store;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/**
	 * Clears every application contact past retention.
	 * @return the applications whose contact was cleared
	 */
	public int purge() {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		Instant cutoff = now.minus(KEEP);
		List<UUID> due = store.dueContactRemoval(cutoff);
		int cleared = 0;
		int failed = 0;
		for (UUID id : due) {
			try {
				if (Boolean.TRUE.equals(tx.execute(status -> store.clearContactIfDue(id, cutoff, now)))) {
					cleared++;
				}
			}
			catch (RuntimeException ex) {
				failed++;
				log.warn("Application contact retention: clearing application {} failed; it is retried at the next"
						+ " purge", id, ex);
			}
		}
		log.info("Application contact retention: cleared the contact of {} application(s) with no status change in {}"
				+ " days; {} failed", cleared, KEEP.toDays(), failed);
		return cleared;
	}

}
