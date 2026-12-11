package com.jobhunt.platform.http;

import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * A completed outbound response.
 * @param uri the URI that produced this response, after any redirects
 * @param statusCode the HTTP status code
 * @param headers response headers, keyed by lower-case name
 * @param body the raw response body
 */
public record OutboundResponse(URI uri, int statusCode, Map<String, List<String>> headers, byte[] body) {

	public OutboundResponse {
		Map<String, List<String>> lowerCased = new HashMap<>();
		headers.forEach((name, values) -> lowerCased.merge(name.toLowerCase(Locale.ROOT), List.copyOf(values),
				(a, b) -> Stream.concat(a.stream(), b.stream()).toList()));
		headers = Map.copyOf(lowerCased);
		body = body.clone();
	}

	@Override
	public byte[] body() {
		return body.clone();
	}

	public Optional<String> header(String name) {
		return Optional.ofNullable(headers.get(name.toLowerCase(Locale.ROOT)))
			.filter(values -> !values.isEmpty())
			.map(List::getFirst);
	}

	/** The body decoded with the charset from {@code Content-Type}, defaulting to UTF-8. */
	public String bodyAsString() {
		return new String(body, charset());
	}

	private Charset charset() {
		return header("content-type").flatMap(OutboundResponse::charsetParameter).orElse(StandardCharsets.UTF_8);
	}

	private static Optional<Charset> charsetParameter(String contentType) {
		for (String part : contentType.split(";")) {
			String trimmed = part.trim();
			if (trimmed.regionMatches(true, 0, "charset=", 0, 8)) {
				try {
					return Optional.of(Charset.forName(trimmed.substring(8).replace("\"", "").trim()));
				}
				catch (IllegalArgumentException ex) {
					return Optional.empty();
				}
			}
		}
		return Optional.empty();
	}

}
