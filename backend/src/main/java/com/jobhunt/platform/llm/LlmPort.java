package com.jobhunt.platform.llm;

/**
 * The only way the application reaches Claude (AD-10). Responses use structured outputs mapped to
 * {@link LlmRequest#outputType()}. {@link AnthropicLlmAdapter} is the real adapter; tests use an in-memory fake.
 */
public interface LlmPort {

	/**
	 * Whether Claude can be called at all: {@code false} when no API key is configured, in which case
	 * {@link #complete} throws {@link LlmNotConfiguredException} without any request.
	 */
	boolean configured();

	/**
	 * Makes one structured-output call.
	 * @throws LlmNotConfiguredException if {@link #configured()} is {@code false}
	 * @throws LlmException if Claude fails, refuses, or returns output that does not fit {@code outputType}
	 */
	<T> LlmResponse<T> complete(LlmRequest<T> request);

}
