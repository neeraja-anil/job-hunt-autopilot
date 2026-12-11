package com.jobhunt.sourcing.watchlist;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The watch list's page: the active boards (fetched on every full Run) and the name-guess proposals waiting for the
 * user, each by company. Removed and rejected boards are not listed.
 */
record WatchListResponse(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<WatchListEntry> active,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<WatchListEntry> proposals) {

	static WatchListResponse of(WatchListService.WatchList list) {
		return new WatchListResponse(list.active().stream().map(WatchListEntry::of).toList(),
				list.proposals().stream().map(WatchListEntry::of).toList());
	}

}
