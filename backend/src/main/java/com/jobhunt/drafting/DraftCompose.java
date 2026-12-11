package com.jobhunt.drafting;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Gmail compose for a draft (AD-7), for {@code tracking}'s "from-draft" entry point. The recipient is never part of
 * the draft: it is read when this is called, as the posting's first contact with an email, so a contact edited after
 * drafting is the one written to. Nothing is sent: the user opens the URL, attaches the resume and clicks Send.
 */
public interface DraftCompose {

	/** The longest URL-encoded body put in the compose URL; a longer one is left out for the user to paste. */
	int MAX_ENCODED_BODY = 1_800;

	/** The draft as compose would use it now; empty when there is no draft with that id. */
	Optional<Compose> compose(UUID draftId);

	/**
	 * Tells drafting whether the draft now has an open application sent from it; while it has, its edits are locked.
	 * Called by {@code tracking} whenever such an application is created, changes status or is removed.
	 */
	void markSent(UUID draftId, boolean sent);

	/**
	 * A draft ready for Gmail compose.
	 * @param to the posting's current first contact email; {@code null} when it has none, and then {@code url} has no
	 * {@code to}
	 * @param subject the user's subject when edited, otherwise the generated one
	 * @param body the user's body when edited, otherwise the generated one
	 * @param url {@code https://mail.google.com/mail/?view=cm&fs=1&to=…&su=…&body=…}; without {@code body} when
	 * {@code copyBody}
	 * @param copyBody the URL-encoded body is longer than {@value #MAX_ENCODED_BODY} characters, so it is left out of
	 * the URL and the user pastes it
	 */
	record Compose(UUID draftId, UUID postingId, String to, String subject, String body, String url,
			boolean copyBody) {

		public Compose {
			Objects.requireNonNull(draftId, "draftId");
			Objects.requireNonNull(postingId, "postingId");
			Objects.requireNonNull(subject, "subject");
			Objects.requireNonNull(body, "body");
		}

	}

}
