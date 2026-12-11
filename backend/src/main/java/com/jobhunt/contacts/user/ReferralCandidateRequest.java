package com.jobhunt.contacts.user;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A referral candidate the user adds or edits. Blank fields count as absent; the name is required.
 * @param profileUrl must be an {@code https://} {@code linkedin.com} link when given
 */
record ReferralCandidateRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = ReferralInput.MAX_TEXT,
				example = "Rahul Menon") String name,
		@Schema(types = { "string", "null" }, maxLength = ReferralInput.MAX_TEXT,
				example = "Senior Engineer") String role,
		@Schema(types = { "string", "null" }, maxLength = ReferralInput.MAX_URL,
				example = "https://www.linkedin.com/in/rahul") String profileUrl,
		@Schema(types = { "string", "null" }, maxLength = ReferralInput.MAX_NOTES) String notes) {
}
