package com.jobhunt.drafting.engine;

import java.util.Objects;

import com.jobhunt.sourcing.PostingForDrafting;

/**
 * What an engine drafts from.
 * @param contactName the full name of the posting's first contact with a name; {@code null} when none has one
 */
public record DraftInput(PostingForDrafting posting, String contactName) {

	public DraftInput {
		Objects.requireNonNull(posting, "posting");
		contactName = contactName == null || contactName.isBlank() ? null : contactName.strip();
	}

	/** The greeting by {@link FirstNames#of}: the contact's first name, or "Hiring Team". */
	public String firstName() {
		return FirstNames.of(contactName);
	}

}
