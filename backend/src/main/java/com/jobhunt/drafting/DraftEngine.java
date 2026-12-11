package com.jobhunt.drafting;

/** Which engine chose a draft's facts. Stored as text on the draft. */
public enum DraftEngine {

	/** The free, deterministic fact matching: no network, no key (the user's no-key decision, 2026-11-04). */
	FREE,

	/** Claude chose the facts, the bridge sentences, the first name and the location line; the code checked them. */
	CLAUDE

}
