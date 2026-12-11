package com.jobhunt.drafting;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A referral candidate's connection note and follow-up message (CAP-6, AD-11), as read: the generated texts greet the
 * candidate by their current first name. The generated texts never change; the user's edits sit beside them.
 * @param factId the profile fact the message's match point cites
 * @param generatedNote at most 199 characters; {@code null} when the note could not fit, and then {@code noteProblem}
 * says so
 * @param noteProblem why there is no generated note; {@code null} when there is one
 * @param editedNote the user's note, at most 199 characters; {@code null} when the generated one is used
 * @param editedMessage the user's message; {@code null} when the generated one is used
 * @param editedAt when the user last saved or reset an edit; {@code null} when never
 */
public record ReferralDraft(UUID id, UUID candidateId, UUID postingId, DraftEngine engine, String factId,
		String profileVersion, String generatedNote, String noteProblem, String generatedMessage, String editedNote,
		String editedMessage, Instant createdAt, Instant editedAt) {

	public ReferralDraft {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(candidateId, "candidateId");
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(engine, "engine");
		Objects.requireNonNull(factId, "factId");
		Objects.requireNonNull(profileVersion, "profileVersion");
		Objects.requireNonNull(generatedMessage, "generatedMessage");
		Objects.requireNonNull(createdAt, "createdAt");
	}

	/** The note to paste: the user's when set, otherwise the generated one; {@code null} when there is neither. */
	public String note() {
		return editedNote != null ? editedNote : generatedNote;
	}

	/** The message to paste: the user's when set, otherwise the generated one. */
	public String message() {
		return editedMessage != null ? editedMessage : generatedMessage;
	}

	/** Whether the user's edits replace any of the generated text. */
	public boolean edited() {
		return editedNote != null || editedMessage != null;
	}

}
