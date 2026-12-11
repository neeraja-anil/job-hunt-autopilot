package com.jobhunt.inbox.postings;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One source's credit for a posting (AD-15), rendered as one link.
 * @param sourceName the source, such as {@code himalayas} or {@code infopark}; {@code paste} for a job the user pasted
 * @param sourceUrl that source's page for the job; {@code null} for a paste with no URL, which has no link
 * @param site for a paste whose URL is on an assisted-only site, that site's name ("LinkedIn"); {@code null} otherwise
 */
public record InboxCredit(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String sourceName,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The source's page for the job; null for a paste with no URL (no link)") String sourceUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "For a paste from an assisted-only site, its name (“Added by you from LinkedIn”); null otherwise") String site) {
}
