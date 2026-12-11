package com.jobhunt.sourcing;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * What scoring reads of a claimed {@link Stage#NEW} posting.
 * @param locationRestrictions where remote candidates may be, as the source lists them; empty when unrestricted
 * @param description the full description; {@code null} means only a preliminary score is possible
 * @param salaryText the stated pay as display text (e.g. "INR 900,000–2,000,000 per year"); {@code null} when not
 * stated
 * @param attempts failed attempts so far at the posting's current stage
 * @param restoredAt when the user last restored the posting from {@link Stage#DROPPED}; {@code null} when never.
 * A restored posting qualifies whatever its score (the user's choice overrides the scorer)
 */
public record PostingForScoring(UUID id, String title, String company, String location, WorkMode workMode,
		List<String> locationRestrictions, String description, String salaryText, int attempts, Instant restoredAt) {

	public PostingForScoring {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(company, "company");
		Objects.requireNonNull(location, "location");
		Objects.requireNonNull(workMode, "workMode");
		locationRestrictions = List.copyOf(locationRestrictions);
	}

	/** Whether the posting has a full description, so it gets a full score rather than a preliminary one. */
	public boolean hasDescription() {
		return description != null && !description.isBlank();
	}

	/** Whether the user restored the posting, so scoring qualifies it with no prefilter and no threshold. */
	public boolean restored() {
		return restoredAt != null;
	}

}
