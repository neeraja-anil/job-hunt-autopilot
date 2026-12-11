package com.jobhunt.scoring;

/** How the posting's required experience compares with the profile's experience band. Stored as text. */
public enum ExperienceFit {

	/** Asks for less experience than the band (e.g. a fresher role). */
	BELOW,

	/** Overlaps the band. */
	WITHIN,

	/** Asks for more experience than the band. */
	ABOVE,

	/** The posting does not say. */
	NOT_STATED

}
