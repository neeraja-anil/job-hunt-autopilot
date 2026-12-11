package com.jobhunt.contacts;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.jobhunt.sourcing.Stage;

/**
 * One posting attempt of the contacts step.
 * @param stageBefore always {@code SCORED}
 * @param stageAfter {@code CONTACTS_READY} on success; {@code SCORED} or {@code NEEDS_ATTENTION} when it failed
 * @param published published contacts recorded; 0 on failure
 * @param extracted contacts found in the description and recorded; 0 on failure
 * @param error why the attempt failed; {@code null} on success
 */
public record ContactsAttempt(UUID postingId, Stage stageBefore, Stage stageAfter, int published, int extracted,
		String error, Instant startedAt, Instant finishedAt) {

	public ContactsAttempt {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(stageBefore, "stageBefore");
		Objects.requireNonNull(stageAfter, "stageAfter");
		Objects.requireNonNull(startedAt, "startedAt");
		Objects.requireNonNull(finishedAt, "finishedAt");
	}

	public boolean failed() {
		return error != null;
	}

}
