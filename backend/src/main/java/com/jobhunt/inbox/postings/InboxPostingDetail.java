package com.jobhunt.inbox.postings;

import java.time.OffsetDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jobhunt.scoring.ExperienceFit;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The posting detail page: the list fields plus the full score, the description, the hiring contacts and the
 * referrals.
 * @param insights the score's points: a full score's, or a keyword preliminary score's; empty for a Claude
 * preliminary score or no score
 * @param experienceFit the full score's experience fit; {@code null} otherwise
 * @param description the full description as plain text, never HTML; {@code null} when the source gave none
 * @param applyUrl where the user applies, opened in a new tab; {@code null} for a job pasted with no URL
 * @param restoredAt when the user last restored the posting, at the IST offset; {@code null} when never
 * @param contacts published first, then extracted, then the user's; the "not found" mark is on {@code posting}
 * @param peopleSearchLinks LinkedIn People searches for the company, for a qualifying posting; empty otherwise
 * @param contactsRemoved retention deleted the posting's contact details 90 days after its last activity, and it has
 * no contacts now
 * @param application the posting's open application, else its latest; absent when it has none (removed ones never
 * show)
 * @param draft the posting's application email draft; absent when it has none
 * @param referrals the referral searches and the people the user picked, with their notes and messages
 * @param runActive a Run is executing now, so the posting may still move on; the page re-reads it until none is
 */
public record InboxPostingDetail(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) InboxPosting posting,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> insights,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				allowableValues = { "BELOW", "WITHIN", "ABOVE", "NOT_STATED" },
				description = "How the required experience compares with the profile's band; null without a full score") ExperienceFit experienceFit,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Plain text; null when the source gave no description") String description,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Where the user applies; null for a job pasted with no URL") String applyUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "date-time",
				description = "When the user last restored the posting, in IST; null when never") OffsetDateTime restoredAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<InboxContact> contacts,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "LinkedIn People searches to open by hand, for a qualifying posting; empty otherwise") List<InboxPeopleSearchLink> peopleSearchLinks,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Contact details were removed 90 days after the last activity, and there are none now") boolean contactsRemoved,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(
				description = "The posting's open application, else its latest; absent when it has none") InboxApplication application,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(
				description = "The posting's application email draft; absent when it has none") InboxDraft draft,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) InboxReferrals referrals,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "A Run is executing now, so the posting may still move on") boolean runActive) {
}
