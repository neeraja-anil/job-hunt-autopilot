package com.jobhunt.pipeline;

/** The two kinds of Run (AD-13). */
public enum RunKind {

	/** Collection, then the per-posting steps over every posting that needs one. */
	FULL,

	/** Only the per-posting steps, over the given postings; skips collection. */
	TARGETED

}
