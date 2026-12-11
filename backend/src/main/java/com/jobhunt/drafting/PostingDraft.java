package com.jobhunt.drafting;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A posting's application email draft (AD-11). The generated subject and body never change; the user's edits sit
 * beside them.
 * @param factIds the profile facts its match points cite, in order
 * @param profileVersion the candidate profile it was made with
 * @param editedSubject the user's subject; {@code null} when the generated one is used
 * @param editedBody the user's body; {@code null} when the generated one is used
 * @param generatedBody as stored, {@code {first_name}} is unfilled; as read through {@link DraftQueries} or
 * {@link DraftCompose}, it is filled from the posting's current contact
 * @param editedAt when the user last saved or reset an edit; {@code null} when never
 * @param sent the draft has an open application sent from it, so its edits are locked
 */
public record PostingDraft(UUID id, UUID postingId, DraftEngine engine, List<String> factIds, String profileVersion,
		String generatedSubject, String generatedBody, String editedSubject, String editedBody, Instant createdAt,
		Instant editedAt, boolean sent) {

	public PostingDraft {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(engine, "engine");
		factIds = List.copyOf(factIds);
		Objects.requireNonNull(profileVersion, "profileVersion");
		Objects.requireNonNull(generatedSubject, "generatedSubject");
		Objects.requireNonNull(generatedBody, "generatedBody");
		Objects.requireNonNull(createdAt, "createdAt");
	}

	/** The subject compose uses: the user's when set, otherwise the generated one. */
	public String subject() {
		return editedSubject != null ? editedSubject : generatedSubject;
	}

	/** The body compose uses: the user's when set, otherwise the generated one. */
	public String body() {
		return editedBody != null ? editedBody : generatedBody;
	}

	/** The same draft with the greeting filled in. */
	public PostingDraft withGeneratedBody(String body) {
		return new PostingDraft(id, postingId, engine, factIds, profileVersion, generatedSubject, body, editedSubject,
				editedBody, createdAt, editedAt, sent);
	}

	/** Whether the user's edits replace any of the generated text. */
	public boolean edited() {
		return editedSubject != null || editedBody != null;
	}

}
