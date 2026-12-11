package com.jobhunt.drafting.user;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.drafting.PostingDraft;
import com.jobhunt.platform.Ist;
import io.swagger.v3.oas.annotations.media.Schema;

/** A draft after an edit or reset: what compose now uses, and whether it is the user's text. */
record DraftView(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID postingId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) DraftEngine engine,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The profile facts its match points cite") List<String> factIds,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The user's subject when edited, otherwise the generated one") String subject,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The user's body when edited, otherwise the generated one") String body,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String generatedSubject,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String generatedBody,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The user's edits replace some of the generated text") boolean edited,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "In IST") OffsetDateTime createdAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "It has an open application sent from it, so it cannot be edited") boolean sent) {

	static DraftView of(PostingDraft draft) {
		return new DraftView(draft.id(), draft.postingId(), draft.engine(), draft.factIds(), draft.subject(),
				draft.body(), draft.generatedSubject(), draft.generatedBody(), draft.edited(),
				draft.createdAt().atZone(Ist.ZONE).toOffsetDateTime(), draft.sent());
	}

}
