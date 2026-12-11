package com.jobhunt.tracking;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * What a posting's page shows of its application.
 * @param appliedAt the IST calendar date the user applied
 * @param draftId the draft it was sent from (Open in Gmail); {@code null} otherwise
 */
public record PostingApplication(UUID id, LocalDate appliedAt, ApplicationStatus status, UUID draftId) {

	public PostingApplication {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(appliedAt, "appliedAt");
		Objects.requireNonNull(status, "status");
	}

}
