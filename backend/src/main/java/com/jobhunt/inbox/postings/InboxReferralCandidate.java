package com.jobhunt.inbox.postings;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jobhunt.contacts.ReferralState;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One person the user picked to ask for a referral, with their note and message.
 * @param profileUrl an {@code https://} {@code linkedin.com} link, opened by the user in a new tab; {@code null} when
 * none
 * @param draft absent when drafting failed; the user can draft it again
 */
public record InboxReferralCandidate(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String role,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "An https:// linkedin.com link; null when none") String profileUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String notes,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ReferralState state,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "When the state was set, in IST") OffsetDateTime stateChangedAt,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(
				description = "The note and message; absent when drafting failed") InboxReferralDraft draft) {
}
