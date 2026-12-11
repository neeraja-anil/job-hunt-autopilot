package com.jobhunt.sourcing.checklist;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Builds a URL query string with every value percent-encoded; spaces become {@code %20}, never {@code +}. */
final class QueryString {

	private final StringBuilder query = new StringBuilder();

	QueryString add(String name, String value) {
		query.append(query.isEmpty() ? '?' : '&').append(encode(name)).append('=').append(encode(value));
		return this;
	}

	@Override
	public String toString() {
		return query.toString();
	}

	/** {@link URLEncoder} is form encoding: a literal {@code +} is already {@code %2B}, so any {@code +} left is a space. */
	static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

}
