package com.jobhunt.inbox.postings;

import java.time.OffsetDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The All jobs view (CAP-19): stored postings in any stage that match the filters.
 * @param postings newest first seen first; the first 200
 * @param total every posting the filters matched, before the cut
 * @param sources every source name some posting is credited to, sorted, for the source filter
 * @param runStartedAt with a {@code run} filter, when that Run started, at the IST offset; {@code null} otherwise
 */
public record AllPostings(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<InboxPosting> postings,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Every posting the filters matched, before the cut to 200") long total,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Every source name some posting is credited to, sorted") List<String> sources,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "date-time",
				description = "With a run filter, when that Run started, in IST; null otherwise") OffsetDateTime runStartedAt) {
}
