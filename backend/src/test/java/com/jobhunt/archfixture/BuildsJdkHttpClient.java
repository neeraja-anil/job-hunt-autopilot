package com.jobhunt.archfixture;

import java.net.http.HttpClient;

class BuildsJdkHttpClient {

	HttpClient client() {
		return HttpClient.newBuilder().build();
	}

}
