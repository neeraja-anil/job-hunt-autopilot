package com.jobhunt.tracking.user;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * "Mark replied" (story 13, CAP-9): when a reply came and who sent it. Marking again replaces both.
 * @param replyReceivedAt the IST date; today when absent, never in the future nor before the date applied
 * @param repliedBy who replied, such as "Anu (TA)": required, 1 to 200 characters (code points) once trimmed
 */
record ReplyRequest(
		@Schema(types = { "string", "null" }, format = "date",
				description = "The IST date the reply came; today when absent, never in the future nor before the date applied") LocalDate replyReceivedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = ApplicationInput.MAX_REPLIED_BY,
				example = "Anu (TA)") String repliedBy) {
}
