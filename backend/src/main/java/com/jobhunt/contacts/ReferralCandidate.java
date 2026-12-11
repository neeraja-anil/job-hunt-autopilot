package com.jobhunt.contacts;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Someone at a posting's company the user picked to ask for a referral (CAP-6, AD-20), found by hand through the
 * LinkedIn People searches. Personal data: the 90-day retention job deletes it with the posting's contacts.
 * @param role their role, as the user typed it; {@code null} when none
 * @param profileUrl an {@code https://} {@code linkedin.com} profile link; {@code null} when none
 * @param notes the user's own notes; {@code null} when none
 * @param stateChangedAt when {@code state} was set
 */
public record ReferralCandidate(UUID id, UUID postingId, String name, String role, String profileUrl, String notes,
		ReferralState state, Instant stateChangedAt, Instant createdAt, Instant updatedAt) {

	public ReferralCandidate {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(state, "state");
		Objects.requireNonNull(stateChangedAt, "stateChangedAt");
		Objects.requireNonNull(createdAt, "createdAt");
		Objects.requireNonNull(updatedAt, "updatedAt");
	}

}
