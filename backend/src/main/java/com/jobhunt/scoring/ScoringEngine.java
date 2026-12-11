package com.jobhunt.scoring;

/** Which engine scored a posting. Stored as text on its score row. */
public enum ScoringEngine {

	/** Claude, through {@code LlmPort}; needs an API key. */
	CLAUDE,

	/** The free, deterministic keyword scorer: no network, no key. */
	KEYWORD

}
