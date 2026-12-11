package com.jobhunt.tracking.user;

import java.time.OffsetDateTime;

import com.jobhunt.platform.Ist;
import com.jobhunt.tracking.ApplicationStatus;
import com.jobhunt.tracking.StatusActor;
import com.jobhunt.tracking.store.StatusChange;
import io.swagger.v3.oas.annotations.media.Schema;

/** One status history row: never edited. */
record TrackerStatusChange(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ApplicationStatus status,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) StatusActor actor,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-11-04T09:12:00+05:30",
				description = "In IST") OffsetDateTime changedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Why it was written, such as \"Undo applied\"; null for an ordinary change") String note) {

	static TrackerStatusChange of(StatusChange change) {
		return new TrackerStatusChange(change.status(), change.actor(),
				change.changedAt().atZone(Ist.ZONE).toOffsetDateTime(), change.note());
	}

}
