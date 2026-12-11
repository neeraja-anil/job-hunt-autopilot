package com.jobhunt.inbox.postings;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.jobhunt.drafting.DraftEngine;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The posting's application email draft, as its page shows it: the text compose uses, editable, with the generated
 * text to reset to. The recipient is not part of it: Open in Gmail writes to the posting's current contact email.
 */
public record InboxDraft(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "FREE: chosen by fact matching; CLAUDE: chosen by Claude and checked") DraftEngine engine,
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
}
