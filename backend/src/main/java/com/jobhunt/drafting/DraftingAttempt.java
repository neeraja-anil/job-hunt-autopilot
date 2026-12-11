package com.jobhunt.drafting;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.jobhunt.sourcing.Stage;

/**
 * One posting attempt of the drafting step.
 * @param stageBefore always {@code CONTACTS_READY}
 * @param stageAfter {@code DRAFTED} on success; {@code CONTACTS_READY} or {@code NEEDS_ATTENTION} when it failed
 * @param engine the engine the attempt used
 * @param detail what happened on success (the facts cited, or that an earlier draft was kept); {@code null} on failure
 * @param error why the attempt failed; {@code null} on success
 * @param llmCalls Claude calls the attempt made, 0 or 1
 */
public record DraftingAttempt(UUID postingId, Stage stageBefore, Stage stageAfter, DraftEngine engine, String detail,
		String error, int llmCalls, long inputTokens, long outputTokens, Instant startedAt, Instant finishedAt) {

	public DraftingAttempt {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(stageBefore, "stageBefore");
		Objects.requireNonNull(stageAfter, "stageAfter");
		Objects.requireNonNull(engine, "engine");
		Objects.requireNonNull(startedAt, "startedAt");
		Objects.requireNonNull(finishedAt, "finishedAt");
	}

	public boolean failed() {
		return error != null;
	}

}
