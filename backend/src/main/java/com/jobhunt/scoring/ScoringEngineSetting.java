package com.jobhunt.scoring;

/** {@code jobhunt.scoring.engine}: which engine scores postings. */
public enum ScoringEngineSetting {

	/** Claude when an API key is configured, otherwise the keyword engine. The default. */
	AUTO,

	/** Always the keyword engine; Claude is never called, even with a key. */
	KEYWORD,

	/** Always Claude; without a key, postings that need a score stay {@code NEW} and the Run is {@code PARTIAL}. */
	CLAUDE;

	/** The engine this setting picks, given whether Claude has an API key. */
	public ScoringEngine resolve(boolean llmConfigured) {
		return switch (this) {
			case AUTO -> llmConfigured ? ScoringEngine.CLAUDE : ScoringEngine.KEYWORD;
			case KEYWORD -> ScoringEngine.KEYWORD;
			case CLAUDE -> ScoringEngine.CLAUDE;
		};
	}

}
