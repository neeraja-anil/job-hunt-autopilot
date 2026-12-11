package com.jobhunt.scoring;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.jobhunt.sourcing.Stage;

/**
 * One posting attempt of the scoring step.
 * @param stageBefore always {@code NEW}
 * @param stageAfter {@code SCORED}, {@code PRELIM_SCORED} or {@code DROPPED} when decided; {@code NEW} or
 * {@code NEEDS_ATTENTION} when it failed
 * @param result how the attempt ended
 * @param detail what decided it: the prefilter rule, or the score and kind; {@code null} on failure
 * @param error why the attempt failed; {@code null} unless {@link Result#FAILED}
 * @param llmCalls Claude calls the attempt made, 0 or 1
 */
public record ScoringAttempt(UUID postingId, Stage stageBefore, Stage stageAfter, Result result, String detail,
		String error, int llmCalls, long inputTokens, long outputTokens, Instant startedAt, Instant finishedAt) {

	public ScoringAttempt {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(stageBefore, "stageBefore");
		Objects.requireNonNull(stageAfter, "stageAfter");
		Objects.requireNonNull(result, "result");
		Objects.requireNonNull(startedAt, "startedAt");
		Objects.requireNonNull(finishedAt, "finishedAt");
	}

	public boolean failed() {
		return result == Result.FAILED;
	}

	public enum Result {

		/** Scored at or above the threshold: {@code SCORED} or {@code PRELIM_SCORED}. */
		QUALIFIED,

		/** A profile exclusion matched, in the prefilter or as Claude's disqualifier: {@code DROPPED(EXCLUDED)}. */
		EXCLUDED,

		/** Scored below the threshold: {@code DROPPED(BELOW_THRESHOLD)}. */
		BELOW_THRESHOLD,

		/** Claude failed, refused or returned invalid output, or storing the result failed. */
		FAILED

	}

}
