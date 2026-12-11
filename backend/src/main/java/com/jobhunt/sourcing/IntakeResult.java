package com.jobhunt.sourcing;

import java.util.Objects;
import java.util.UUID;

/**
 * The answer to a paste or an attached description.
 * @param postingId the canonical posting the job is now credited to
 * @param stage that posting's stage now
 * @param dropReason why it is dropped; {@code null} unless {@link Stage#DROPPED}
 * @param runNeeded the posting is {@code NEW} because of this request, so a targeted Run should process it now
 */
public record IntakeResult(IntakeOutcome outcome, UUID postingId, Stage stage, DropReason dropReason,
		boolean runNeeded) {

	public IntakeResult {
		Objects.requireNonNull(outcome, "outcome");
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(stage, "stage");
	}

}
