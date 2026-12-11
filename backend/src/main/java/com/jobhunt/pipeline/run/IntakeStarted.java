package com.jobhunt.pipeline.run;

import java.util.UUID;

import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.IntakeOutcome;
import com.jobhunt.sourcing.Stage;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The answer to a paste or an attached description.
 * @param outcome what was done with it
 * @param postingId the posting it is credited to
 * @param runId the targeted Run that processes the posting; {@code null} when none started (nothing to do, or it could
 * not be queued, in which case the next full Run processes it)
 * @param stage the posting's stage now
 * @param dropReason why it is dropped; {@code null} unless {@code DROPPED}
 */
record IntakeStarted(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "ALREADY_SEEN: pasted before. SEEN_EARLIER: a duplicate of a dropped posting (offer Restore)."
						+ " UPDATED: its full description was attached to a preliminary posting."
						+ " ALREADY_LISTED: a duplicate of a listed posting. CREATED: a new posting") IntakeOutcome outcome,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID postingId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "uuid",
				description = "The targeted Run that processes the posting; null when none started") UUID runId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Stage stage,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				implementation = DropReason.class,
				description = "Why the posting is dropped; null unless DROPPED") DropReason dropReason) {
}
