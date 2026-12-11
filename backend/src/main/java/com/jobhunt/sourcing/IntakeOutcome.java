package com.jobhunt.sourcing;

/** What {@link PostingIntake} did with a pasted job (AD-17), checked in this order. */
public enum IntakeOutcome {

	/** This very job was pasted before (same normalized URL, or same text when there is no URL). */
	ALREADY_SEEN,

	/** A duplicate of a posting the app dropped earlier: credited to it, which stays dropped; Restore is offered. */
	SEEN_EARLIER,

	/**
	 * A duplicate of a posting with no description (preliminary, or still waiting to be scored): the pasted
	 * description was attached, and the posting is {@code NEW}, to be scored now.
	 */
	UPDATED,

	/** A duplicate of a posting already listed (qualifying, applied, or waiting in the pipeline): credited to it. */
	ALREADY_LISTED,

	/** A new posting, stored as {@code NEW}. */
	CREATED

}
