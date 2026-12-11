package com.jobhunt.platform.llm;

/** Claude was asked for while no API key is configured; no request was made. */
public class LlmNotConfiguredException extends LlmException {

	public static final String MESSAGE = "ANTHROPIC_API_KEY is not set";

	public LlmNotConfiguredException() {
		super(MESSAGE);
	}

}
