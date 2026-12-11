package com.jobhunt.tracking.store;

import java.time.Instant;
import java.util.Objects;

import com.jobhunt.tracking.ApplicationStatus;
import com.jobhunt.tracking.StatusActor;

/**
 * One {@code tracking_status_history} row: a status an application took, who set it and when. Never edited.
 * @param note why it was written, such as "Undo applied"; {@code null} for an ordinary change
 */
public record StatusChange(ApplicationStatus status, StatusActor actor, String note, Instant changedAt) {

	public StatusChange {
		Objects.requireNonNull(status, "status");
		Objects.requireNonNull(actor, "actor");
		Objects.requireNonNull(changedAt, "changedAt");
	}

}
