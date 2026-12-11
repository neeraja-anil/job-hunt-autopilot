package com.jobhunt.sourcing;

import java.util.Objects;
import java.util.UUID;

/**
 * What the {@code drafting} step reads of a claimed {@link Stage#CONTACTS_READY} posting (AD-11).
 * @param location as the first source gave it; may be blank
 * @param description the full description as plain text; {@code null} or blank when there is none
 * @param attempts failed attempts so far at the posting's current stage
 */
public record PostingForDrafting(UUID id, String title, String company, String location, WorkMode workMode,
		String description, int attempts) {

	public PostingForDrafting {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(company, "company");
		Objects.requireNonNull(workMode, "workMode");
		location = location == null ? "" : location;
	}

}
