package com.jobhunt.sourcing.checklist;

import java.time.Instant;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * @param id the link's id, for ticking it
 * @param site the site the link searches
 * @param label what the link covers, such as {@code Kochi (on-site or hybrid)}
 * @param url the search URL, opened by the user in a new tab; the app never requests it (AD-9)
 * @param openedAt when the user ticked the link as opened, or {@code null}
 */
public record SearchLinkView(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) SearchSite site,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String label,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String url,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "date-time",
				description = "When the link was ticked as opened; null when unticked") Instant openedAt) {
}
