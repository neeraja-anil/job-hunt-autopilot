package com.jobhunt.sourcing.watchlist;

/** How a board came onto the watch list. Stored as text. */
public enum WatchOrigin {
	/** Added by the user on the watch-list page. */
	USER,
	/** Added automatically: a pasted posting's link was on this board. */
	APPLY_URL,
	/** Proposed after a name-based probe found the board with jobs. */
	NAME_GUESS
}
