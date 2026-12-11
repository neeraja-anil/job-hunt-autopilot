package com.jobhunt.inbox.postings;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.jobhunt.drafting.DraftEngine;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A referral candidate's connection note (at most 199 characters) and follow-up message, as the page shows them: the
 * text to copy, editable, with the generated text to reset to.
 */
public record InboxReferralDraft(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "FREE: the match point from fact matching; CLAUDE: its bridge by Claude, checked") DraftEngine engine,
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
}
