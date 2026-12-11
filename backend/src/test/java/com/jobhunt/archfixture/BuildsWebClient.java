package com.jobhunt.archfixture;

import org.springframework.web.reactive.function.client.WebClient;

class BuildsWebClient {

	WebClient client() {
		return WebClient.builder().build();
	}

}
