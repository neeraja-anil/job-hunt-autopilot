package com.jobhunt.tracking.user;

import java.time.LocalDate;
import java.util.UUID;

import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationChannel;
import com.jobhunt.tracking.ApplicationStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An application the user adds by hand (CAP-15). Company, role title and status are required; blank text counts as
 * absent.
 * @param postingId the posting to link; when absent, the posting with the same normalized company, title and location
 * first seen in the last 30 days, if any, is linked. A posting is never created
 * @param appliedAt the IST date; today when absent, never in the future
 * @param channel {@code PORTAL} when absent
 * @param workMode {@code UNKNOWN} when absent
 * @param contactNotFound the user found no hiring contact; only with no contact field
 */
record NewApplicationRequest(
		@Schema(types = { "string", "null" }, format = "uuid",
				description = "The posting to link; when absent, a matching posting first seen in the last 30 days is linked if there is one") UUID postingId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = ApplicationInput.MAX_COMPANY,
				example = "Simelabs") String company,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = ApplicationInput.MAX_TITLE,
				example = "Java Developer") String title,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ApplicationStatus status,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_URL,
				description = "An http(s) link to the job") String jobUrl,
		@Schema(types = { "string", "null" }, allowableValues = { "REMOTE", "HYBRID", "ONSITE", "UNKNOWN" },
				description = "UNKNOWN when absent") WorkMode workMode,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_TEXT, example = "Kochi") String location,
		@Schema(types = { "string", "null" }, format = "date",
				description = "The IST date applied; today when absent, never in the future") LocalDate appliedAt,
		@Schema(types = { "string", "null" }, allowableValues = { "EMAIL", "PORTAL", "BOTH" },
				description = "PORTAL when absent") ApplicationChannel channel,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_TEXT) String contactName,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_TEXT) String contactRole,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_EMAIL,
				description = "A valid address; stored lower-cased") String contactEmail,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_PHONE,
				description = "Digits with optional +, spaces, hyphens, dots and brackets; never a tel: link") String contactPhone,
		@Schema(types = { "boolean", "null" },
				description = "No hiring contact was found; only with no contact field") Boolean contactNotFound,
		@Schema(types = { "string", "null" }, pattern = "^[0-9a-f]{64}$",
				description = "The resume version sent, by its hash; absent or null for none. An unknown hash is refused") String resumeHash)
		implements ApplicationFieldsRequest {
}
