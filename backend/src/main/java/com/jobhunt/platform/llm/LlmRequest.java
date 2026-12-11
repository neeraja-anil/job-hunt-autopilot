package com.jobhunt.platform.llm;

import java.util.Objects;

/**
 * One structured-output request to Claude.
 * @param use which configured use (model, effort) this call belongs to
 * @param system the system prompt
 * @param prompt the user prompt
 * @param outputType the record type the structured output is mapped to
 */
public record LlmRequest<T>(LlmUse use, String system, String prompt, Class<T> outputType) {

	public LlmRequest {
		Objects.requireNonNull(use, "use");
		Objects.requireNonNull(system, "system");
		Objects.requireNonNull(prompt, "prompt");
		Objects.requireNonNull(outputType, "outputType");
	}

}
