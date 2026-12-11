package com.jobhunt.archfixture;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;

import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.platform.http.OutboundResponse;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/** Follows the rules: injected Clock, the platform HTTP client, and jsoup only for parsing. */
class Compliant {

	private final Clock clock;

	private final OutboundHttp http;

	Compliant(Clock clock, OutboundHttp http) {
		this.clock = clock;
		this.http = http;
	}

	Instant now() {
		return Instant.now(clock);
	}

	java.time.LocalDate today() {
		return java.time.LocalDate.now(clock.withZone(java.time.ZoneId.of("Asia/Kolkata")));
	}

	Document fetch() {
		OutboundResponse response = http.get(URI.create("https://api.himalayas.app/jobs/api"));
		return Jsoup.parse(response.bodyAsString());
	}

}
