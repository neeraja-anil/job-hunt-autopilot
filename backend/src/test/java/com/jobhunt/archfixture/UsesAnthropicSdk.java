package com.jobhunt.archfixture;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;

class UsesAnthropicSdk {

	AnthropicClient client() {
		return AnthropicOkHttpClient.builder().apiKey("key").build();
	}

}
