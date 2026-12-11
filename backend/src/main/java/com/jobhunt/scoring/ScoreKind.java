package com.jobhunt.scoring;

/** Which score a posting gets. Stored as text. */
public enum ScoreKind {

	/** No description: title, company and location only, against {@code thresholds.prelim}. */
	PRELIM,

	/** From the full description, against {@code thresholds.full}. */
	FULL

}
