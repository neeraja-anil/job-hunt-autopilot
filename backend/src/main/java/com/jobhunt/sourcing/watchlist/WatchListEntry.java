package com.jobhunt.sourcing.watchlist;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import com.jobhunt.platform.Ist;
import com.jobhunt.sourcing.source.AtsType;
import io.swagger.v3.oas.annotations.media.Schema;

/** A board on the watch list, for the page. */
record WatchListEntry(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String company,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) AtsType ats,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "The ATS's display name",
				example = "Greenhouse") String atsName,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String boardToken,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The board's public careers page") String boardUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) WatchStatus status,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) WatchOrigin origin,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "When it came onto the list, in IST") OffsetDateTime createdAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "date-time",
				description = "Its latest fetch, in IST; null before the first") OffsetDateTime lastFetchedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "integer", "null" }, format = "int32",
				description = "The jobs its latest fetch returned; null before the first, or when it failed")
		Integer lastJobCount,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Why its latest fetch failed; null when it succeeded") String lastError) {

	static WatchListEntry of(WatchedCompany entry) {
		return new WatchListEntry(entry.id(), entry.company(), entry.ats(), entry.ats().label(), entry.boardToken(),
				entry.ats().boardPage(entry.boardToken()), entry.status(), entry.origin(), ist(entry.createdAt()),
				ist(entry.lastFetchedAt()), entry.lastJobCount(), entry.lastError());
	}

	private static OffsetDateTime ist(Instant at) {
		return at == null ? null : at.atZone(Ist.ZONE).toOffsetDateTime();
	}

}
