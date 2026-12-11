package com.jobhunt.drafting.referral;

import io.swagger.v3.oas.annotations.media.Schema;

/** The user's connection note and message for a referral candidate; both required. */
record ReferralDraftEditRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = ReferralDraftEdits.MAX_NOTE) String note,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = ReferralDraftEdits.MAX_MESSAGE) String message) {
}
