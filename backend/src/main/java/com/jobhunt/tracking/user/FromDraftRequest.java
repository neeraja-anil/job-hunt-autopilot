package com.jobhunt.tracking.user;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * "Open in Gmail" on a draft.
 * @param resumeHash the resume version the user attaches in Gmail; required for a new application
 */
record FromDraftRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID draftId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The SHA-256 of the resume version attached in Gmail") String resumeHash) {
}
