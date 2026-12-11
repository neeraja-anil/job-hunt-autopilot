package com.jobhunt.pipeline.run;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One step attempt, as {@code pipeline_run_step} logs it (AD-22).
 * @param postingId the posting the attempt worked on; {@code null} for a Run-wide step such as collection
 * @param stageBefore the posting's stage before the attempt, or {@code null}
 * @param stageAfter the posting's stage after the attempt, or {@code null}
 * @param error why the attempt failed, or what partly failed; {@code null} on success, except the scoring step's
 * run-wide row, which always names its engine
 */
record StepAttempt(Step step, UUID postingId, String stageBefore, String stageAfter, StepOutcome outcome,
		String error, Instant startedAt, Instant finishedAt) {

	StepAttempt {
		Objects.requireNonNull(step, "step");
		Objects.requireNonNull(outcome, "outcome");
		Objects.requireNonNull(startedAt, "startedAt");
		Objects.requireNonNull(finishedAt, "finishedAt");
	}

	/** A Run-wide step's attempt. */
	static StepAttempt runWide(Step step, StepOutcome outcome, String error, Instant startedAt, Instant finishedAt) {
		return new StepAttempt(step, null, null, null, outcome, error, startedAt, finishedAt);
	}

}
