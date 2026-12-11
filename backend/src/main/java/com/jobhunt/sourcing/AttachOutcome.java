package com.jobhunt.sourcing;

/** What {@link PostingIntake#attachDescription} did. */
public enum AttachOutcome {

	/** The description was attached and the posting is {@code NEW}, to be scored in full. */
	ATTACHED,

	/** No posting has that id. */
	NOT_FOUND,

	/** The posting has a description already; nothing changed. */
	HAS_DESCRIPTION,

	/** The posting is not {@code PRELIM_SCORED}; nothing changed. */
	NOT_PRELIMINARY

}
