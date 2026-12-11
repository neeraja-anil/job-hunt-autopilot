package com.jobhunt.platform.archfixture;

import com.anthropic.models.messages.MessageCreateParams;

/** Banned even inside platform: only AnthropicLlmAdapter may use the SDK. */
class PlatformUsesAnthropicSdk {

	MessageCreateParams params() {
		return MessageCreateParams.builder().model("claude-haiku-5-5").maxTokens(1).addUserMessage("hi").build();
	}

}
