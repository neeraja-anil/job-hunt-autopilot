package com.jobhunt.inbox.runhealth;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One source's collection result in a Run.
 * @param fetched postings the source returned
 * @param newPostings postings new to the store (eligible or stale)
 * @param eligible of {@code newPostings}, those within 24h
 * @param error why the source failed, or {@code null}
 */
public record RunHealthSource(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String source,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) int fetched,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) int newPostings,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) int eligible,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Why the source failed; null when it succeeded") String error) {
}
