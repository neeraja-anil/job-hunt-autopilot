package com.jobhunt.drafting.engine;

import com.jobhunt.platform.llm.LlmException;

/** Claude's answer was not grounded (AD-11); a failed attempt, with the tokens the call used. */
public class DraftRejectedException extends LlmException {

	public DraftRejectedException(String message, long inputTokens, long outputTokens) {
		super("Claude's draft was rejected: " + message, inputTokens, outputTokens, null);
	}

}
