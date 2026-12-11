package com.jobhunt.platform.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class OutboundResponseTest {

	private static final URI URI_ = URI.create("https://api.himalayas.app/jobs/api");

	@Test
	void findsHeadersWhateverTheCaseOfTheKey() {
		OutboundResponse response = response(Map.of("Content-Type", List.of("text/plain")), new byte[0]);

		assertThat(response.header("content-type")).hasValue("text/plain");
		assertThat(response.header("CONTENT-TYPE")).hasValue("text/plain");
		assertThat(response.headers()).containsOnlyKeys("content-type");
	}

	@Test
	void decodesWithTheDeclaredCharset() {
		OutboundResponse response = response(Map.of("Content-Type", List.of("text/html; charset=ISO-8859-1")),
				"café".getBytes(StandardCharsets.ISO_8859_1));

		assertThat(response.bodyAsString()).isEqualTo("café");
	}

	@Test
	void defaultsToUtf8WithoutContentType() {
		assertThat(response(Map.of(), "café".getBytes(StandardCharsets.UTF_8)).bodyAsString()).isEqualTo("café");
	}

	@Test
	void acceptsAQuotedCharset() {
		OutboundResponse response = response(Map.of("content-type", List.of("text/plain; charset=\"utf-8\"")),
				"café".getBytes(StandardCharsets.UTF_8));

		assertThat(response.bodyAsString()).isEqualTo("café");
	}

	@Test
	void fallsBackToUtf8ForAnUnknownCharset() {
		OutboundResponse response = response(Map.of("content-type", List.of("text/plain; charset=bogus")),
				"café".getBytes(StandardCharsets.UTF_8));

		assertThat(response.bodyAsString()).isEqualTo("café");
	}

	private static OutboundResponse response(Map<String, List<String>> headers, byte[] body) {
		return new OutboundResponse(URI_, 200, headers, body);
	}

}
