package com.jobhunt.tracking.user;

import java.time.LocalDate;
import java.util.Optional;

import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationChannel;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * The user's edit of an application's fields other than its status: every field is replaced, blank text and absent
 * values clearing it, except that an absent {@code appliedAt}, {@code channel} or {@code workMode} keeps the current
 * one. Company and role title are required.
 * @param resumeHash {@code null} when the field is absent, which keeps the current resume; empty when it is JSON
 * {@code null} or blank, which clears it; otherwise the hash of a stored version
 */
record ApplicationEditRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = ApplicationInput.MAX_COMPANY) String company,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = ApplicationInput.MAX_TITLE) String title,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_URL,
				description = "An http(s) link to the job") String jobUrl,
		@Schema(types = { "string", "null" }, allowableValues = { "REMOTE", "HYBRID", "ONSITE", "UNKNOWN" },
				description = "Absent keeps the current one") WorkMode workMode,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_TEXT) String location,
		@Schema(types = { "string", "null" }, format = "date",
				description = "The IST date applied, never in the future; absent keeps the current one") LocalDate appliedAt,
		@Schema(types = { "string", "null" }, allowableValues = { "EMAIL", "PORTAL", "BOTH" },
				description = "Absent keeps the current one") ApplicationChannel channel,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_TEXT) String contactName,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_TEXT) String contactRole,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_EMAIL) String contactEmail,
		@Schema(types = { "string", "null" }, maxLength = ApplicationInput.MAX_PHONE) String contactPhone,
		@Schema(types = { "boolean", "null" },
				description = "No hiring contact was found; only with no contact field") Boolean contactNotFound,
		@Schema(types = { "string", "null" }, pattern = "^[0-9a-f]{64}$",
				description = "The resume version sent, by its hash: absent keeps the current one, null clears it. An unknown hash is refused") @JsonDeserialize(
						using = PresentOrAbsent.class) Optional<String> resumeHash)
		implements ApplicationFieldsRequest {
}
