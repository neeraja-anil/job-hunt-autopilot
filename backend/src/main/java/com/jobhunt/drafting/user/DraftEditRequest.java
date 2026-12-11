package com.jobhunt.drafting.user;

import io.swagger.v3.oas.annotations.media.Schema;

/** The user's subject and body for a draft; both required. */
record DraftEditRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = DraftEdits.MAX_SUBJECT) String subject,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = DraftEdits.MAX_BODY) String body) {
}
