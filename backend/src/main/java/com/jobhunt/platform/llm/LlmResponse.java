package com.jobhunt.platform.llm;

/**
 * A structured Claude response plus the token usage that Run health records (AD-22).
 */
public record LlmResponse<T>(T output, long inputTokens, long outputTokens) {
}
