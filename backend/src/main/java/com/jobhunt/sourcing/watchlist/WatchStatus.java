package com.jobhunt.sourcing.watchlist;

/** Where a board stands on the watch list (AD-19). Stored as text. */
public enum WatchStatus {
	/** Fetched on every full Run. */
	ACTIVE,
	/** Guessed from a company name; waits for the user to confirm or reject it. Never fetched by a Run. */
	PROPOSED,
	/** A proposal the user rejected: never proposed or added automatically again. */
	REJECTED,
	/** Removed by the user: never added automatically again. */
	REMOVED
}
