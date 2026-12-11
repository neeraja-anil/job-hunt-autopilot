package com.jobhunt.platform.archfixture;

import java.net.http.HttpClient;
import java.time.Instant;

import jakarta.mail.Session;

/** Allowed inside platform. */
class PlatformCallsInstantNow {

	Instant now() {
		return Instant.now();
	}

	HttpClient client() {
		return HttpClient.newBuilder().build();
	}

	Session session() {
		return Session.getInstance(new java.util.Properties());
	}

}
