package com.jobhunt.inbox.postings;

import java.time.OffsetDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One morning-view list.
 * @param postings sorted by score, highest first (no score last), then newest first seen; the first 200
 * @param lastRunStartedAt when the latest full Run started, at the IST offset; {@code null} before the first one
 */
public record InboxPostings(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<InboxPosting> postings,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "date-time",
				description = "When the latest full Run started, in IST; null before the first one") OffsetDateTime lastRunStartedAt) {
}
