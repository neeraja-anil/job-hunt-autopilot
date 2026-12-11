package com.jobhunt.sourcing.watchlist;

import java.time.Instant;
import java.util.UUID;

import com.jobhunt.sourcing.source.AtsType;
import com.jobhunt.sourcing.source.WatchedBoard;

/**
 * One {@code sourcing_watchlist_company} row: a company board on the watch list (AD-19).
 * @param lastFetchedAt when the board was last fetched (by a Run, the user's add or the probe); {@code null} before
 * @param lastJobCount the jobs that fetch returned; {@code null} before the first fetch, or when it failed
 * @param lastError why that fetch failed; {@code null} when it succeeded
 */
public record WatchedCompany(UUID id, String company, String normalizedCompany, AtsType ats, String boardToken,
		WatchStatus status, WatchOrigin origin, Instant createdAt, Instant updatedAt, Instant lastFetchedAt,
		Integer lastJobCount, String lastError) {

	/** The board as an adapter receives it. */
	public WatchedBoard board() {
		return new WatchedBoard(company, ats, boardToken);
	}

}
