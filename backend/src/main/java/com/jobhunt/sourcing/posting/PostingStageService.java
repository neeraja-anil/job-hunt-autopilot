package com.jobhunt.sourcing.posting;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link PostingStages}: each operation checks the AD-3 table, then runs one {@code UPDATE … WHERE id = ? AND
 * stage = ?} (or {@code AND description IS NULL}); an update count of 0 means {@code false}. Moving to {@code NEW}
 * (Restore, Retry), or on to the next step's stage ({@code SCORED}, {@code PRELIM_SCORED}, {@code CONTACTS_READY},
 * {@code DRAFTED}), also resets {@code attempts} and {@code last_error}, so each step gets its own
 * {@value PostingStages#MAX_ATTEMPTS} attempts. A recorded failure increments {@code attempts}
 * and, at {@value PostingStages#MAX_ATTEMPTS}, moves the posting to {@code NEEDS_ATTENTION} through the AD-3 table.
 * Joins the caller's transaction when there is one.
 */
@Service
class PostingStageService implements PostingStages {

	private static final Logger log = LoggerFactory.getLogger(PostingStageService.class);

	/** The stages {@link #markApplied} moves to {@code APPLIED}: every one AD-3 allows it from. */
	private static final Set<Stage> NON_TERMINAL = Arrays.stream(Stage.values())
		.filter(stage -> StageTransitions.allowed(stage, Stage.APPLIED))
		.collect(Collectors.toCollection(() -> EnumSet.noneOf(Stage.class)));

	private final PostingRepository postings;

	private final Clock clock;

	private final TransactionTemplate tx;

	PostingStageService(PostingRepository postings, Clock clock, PlatformTransactionManager transactionManager) {
		this.postings = postings;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
	}

	@Override
	public boolean advanceStage(UUID postingId, Stage expectedFrom, Stage to) {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(expectedFrom, "expectedFrom");
		Objects.requireNonNull(to, "to");
		StageTransitions.requireAdvance(expectedFrom, to);
		boolean changed = updated(tx.execute(status -> switch (to) {
			case NEW -> postings.compareAndSetNew(postingId, expectedFrom);
			// On to the next step: it gets its own attempts.
			case SCORED, PRELIM_SCORED, CONTACTS_READY, DRAFTED ->
				postings.compareAndSetStageFreshAttempts(postingId, expectedFrom, to);
			// The failures that led here stay on the posting for the user to see (DROPPED is refused above).
			case NEEDS_ATTENTION, APPLIED, DROPPED -> postings.compareAndSetStage(postingId, expectedFrom, to);
		}));
		log.debug("Posting {} {} -> {}: {}", postingId, expectedFrom, to, changed ? "advanced" : "stage had changed");
		return changed;
	}

	@Override
	public boolean drop(UUID postingId, Stage expectedFrom, DropReason reason) {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(expectedFrom, "expectedFrom");
		Objects.requireNonNull(reason, "reason");
		StageTransitions.requireDrop(expectedFrom);
		boolean changed = updated(tx.execute(status -> postings.compareAndSetDropped(postingId, expectedFrom, reason)));
		log.debug("Posting {} {} -> DROPPED({}): {}", postingId, expectedFrom, reason,
				changed ? "dropped" : "stage had changed");
		return changed;
	}

	@Override
	public boolean restore(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		boolean changed = updated(tx.execute(status -> postings.compareAndSetRestored(postingId, now)));
		log.info("Posting {} DROPPED -> NEW (restored): {}", postingId, changed ? "restored" : "not dropped");
		return changed;
	}

	@Override
	public boolean markApplied(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		boolean changed = updated(tx.execute(status -> postings.compareAndSetAppliedFrom(postingId, NON_TERMINAL)));
		log.info("Posting {} -> APPLIED: {}", postingId, changed ? "applied" : "unknown or already terminal");
		return changed;
	}

	@Override
	public boolean attachFullDescription(UUID postingId, String description) {
		Objects.requireNonNull(postingId, "postingId");
		if (description == null || description.isBlank()) {
			throw new IllegalArgumentException("description must not be blank");
		}
		return updated(tx.execute(status -> postings.attachDescriptionIfMissing(postingId, description)));
	}

	@Override
	public boolean attachFullDescriptionIfPreliminary(UUID postingId, String description) {
		Objects.requireNonNull(postingId, "postingId");
		if (description == null || description.isBlank()) {
			throw new IllegalArgumentException("description must not be blank");
		}
		boolean changed = updated(
				tx.execute(status -> postings.attachDescriptionIfPreliminary(postingId, description)));
		if (changed) {
			log.info("Posting {} PRELIM_SCORED -> NEW (description attached)", postingId);
		}
		return changed;
	}

	@Override
	public Optional<RecordedFailure> recordFailure(UUID postingId, Stage expectedFrom, String error) {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(expectedFrom, "expectedFrom");
		Objects.requireNonNull(error, "error");
		StageTransitions.requireAdvance(expectedFrom, Stage.NEEDS_ATTENTION);
		return tx.execute(status -> {
			if (!updated(postings.incrementAttempts(postingId, expectedFrom, error))) {
				return Optional.<RecordedFailure>empty();
			}
			int attempts = postings.attempts(postingId);
			if (attempts < MAX_ATTEMPTS) {
				log.debug("Posting {} attempt {} at {} failed: {}", postingId, attempts, expectedFrom, error);
				return Optional.of(new RecordedFailure(attempts, expectedFrom));
			}
			if (!advanceStage(postingId, expectedFrom, Stage.NEEDS_ATTENTION)) {
				throw new IllegalStateException("Posting " + postingId + " left " + expectedFrom + " mid-update");
			}
			log.info("Posting {} needs attention after {} failed attempts at {}: {}", postingId, attempts, expectedFrom,
					error);
			return Optional.of(new RecordedFailure(attempts, Stage.NEEDS_ATTENTION));
		});
	}

	private static boolean updated(Integer count) {
		return count != null && count == 1;
	}

}
