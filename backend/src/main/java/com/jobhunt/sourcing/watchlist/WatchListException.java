package com.jobhunt.sourcing.watchlist;

/** A watch-list write that was refused; nothing changed. */
public class WatchListException extends RuntimeException {

	/** Why it was refused. */
	public enum Reason {
		/** The request is invalid, or the board does not exist (400). */
		INVALID,
		/** No such watch-list entry (404). */
		NOT_FOUND,
		/** The entry is not in a state that allows it, or the company is excluded (409). */
		CONFLICT
	}

	private final Reason reason;

	public WatchListException(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}

}
