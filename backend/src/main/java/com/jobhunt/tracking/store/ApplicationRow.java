package com.jobhunt.tracking.store;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

import com.jobhunt.tracking.ApplicationStatus;

/**
 * One stored application.
 * @param postingId the linked posting; {@code null} when it matches none
 * @param resumeHash the resume version sent (story 10); {@code null} when none was recorded
 * @param contactRemovedAt when retention cleared the contact fields; {@code null} when never
 * @param removedAt when the user removed it; {@code null} while it is shown
 * @param draftId the draft it was sent from (Open in Gmail); {@code null} for one added by hand or marked applied
 * @param replyReceivedAt the IST date a reply came ("Mark replied", story 13); {@code null} when none is recorded
 * @param repliedBy who replied; set exactly when {@code replyReceivedAt} is
 */
public record ApplicationRow(UUID id, UUID postingId, ApplicationFields fields, String resumeHash,
		ApplicationStatus status, Instant contactRemovedAt, Instant createdAt, Instant updatedAt, Instant removedAt,
		UUID draftId, LocalDate replyReceivedAt, String repliedBy) {

	public ApplicationRow {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(fields, "fields");
		Objects.requireNonNull(status, "status");
		Objects.requireNonNull(createdAt, "createdAt");
		Objects.requireNonNull(updatedAt, "updatedAt");
		if ((replyReceivedAt == null) != (repliedBy == null)) {
			throw new IllegalArgumentException("a reply needs both its date and who replied");
		}
	}

	/** Retention cleared the contact details and none has been entered since. */
	public boolean contactsRemoved() {
		return contactRemovedAt != null && !ApplicationFields.hasContact(fields.contactName(), fields.contactRole(),
				fields.contactEmail(), fields.contactPhone());
	}

}
