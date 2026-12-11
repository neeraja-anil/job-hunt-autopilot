package com.jobhunt.sourcing;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * What the {@code contacts} step reads of a claimed {@link Stage#SCORED} posting (AD-20).
 * @param description the full description as plain text; {@code null} or blank when there is none
 * @param attempts failed attempts so far at the posting's current stage
 * @param publishedContacts the contacts its sources published, first seen first; empty when none
 */
public record PostingForContacts(UUID id, String company, String description, int attempts,
		List<PublishedPostingContact> publishedContacts) {

	public PostingForContacts {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(company, "company");
		publishedContacts = List.copyOf(publishedContacts);
	}

}
