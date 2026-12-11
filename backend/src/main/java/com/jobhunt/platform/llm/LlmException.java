package com.jobhunt.platform.llm;

/**
 * A Claude call that produced no usable output: an API error, a refusal, or output that does not fit the requested
 * type. Carries the tokens the call used, which still count toward a Run's usage (AD-22).
 */
public class LlmException extends RuntimeException {

	private final long inputTokens;

	private final long outputTokens;

	public LlmException(String message) {
		this(message, 0, 0, null);
	}

	public LlmException(String message, Throwable cause) {
		this(message, 0, 0, cause);
	}

	public LlmException(String message, long inputTokens, long outputTokens, Throwable cause) {
		super(message, cause);
		this.inputTokens = inputTokens;
		this.outputTokens = outputTokens;
	}

	public long inputTokens() {
		return inputTokens;
	}

	public long outputTokens() {
		return outputTokens;
	}

}
