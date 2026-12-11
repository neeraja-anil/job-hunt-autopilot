package com.jobhunt.archfixture;

import org.springframework.web.client.RestClient;

class BuildsRestClient {

	RestClient client() {
		return RestClient.builder().build();
	}

}
