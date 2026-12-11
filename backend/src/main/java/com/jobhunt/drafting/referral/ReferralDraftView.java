package com.jobhunt.drafting.referral;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.drafting.ReferralDraft;
import com.jobhunt.platform.Ist;
import io.swagger.v3.oas.annotations.media.Schema;

/** A referral draft after a draft, an edit or a reset: what the user pastes now, and the generated text. */
record ReferralDraftView(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID candidateId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) DraftEngine engine,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The profile fact the message's match point cites") String factId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The user's note when edited, otherwise the generated one; null when there is neither") String note,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "At most 199 characters; null when the note could not fit") String generatedNote,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Why there is no generated note; null when there is one") String noteProblem,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The user's message when edited, otherwise the generated one") String message,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String generatedMessage,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The user's edits replace some of the generated text") boolean edited,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "In IST") OffsetDateTime createdAt) {

	static ReferralDraftView of(ReferralDraft draft) {
		return new ReferralDraftView(draft.id(), draft.candidateId(), draft.engine(), draft.factId(), draft.note(),
				draft.generatedNote(), draft.noteProblem(), draft.message(), draft.generatedMessage(), draft.edited(),
				draft.createdAt().atZone(Ist.ZONE).toOffsetDateTime());
	}

}
