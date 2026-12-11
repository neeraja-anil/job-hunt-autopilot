package com.jobhunt.tracking;

/**
 * How the user applied (application-record.md). Stored as text. "Mark as applied" on a posting records
 * {@code PORTAL}; a manual application defaults to {@code PORTAL}, and the user picks another when adding or editing.
 */
public enum ApplicationChannel {

	/** By email, through Gmail compose (CAP-5). */
	EMAIL,

	/** On the company's site or a job board. */
	PORTAL,

	/** Both: by email and through the portal, for the same job. */
	BOTH

}
