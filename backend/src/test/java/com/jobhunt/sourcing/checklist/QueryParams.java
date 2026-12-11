package com.jobhunt.sourcing.checklist;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Test helper: decodes a URL's query into name → values, in order. Parses text only; never connects. */
final class QueryParams {

	private QueryParams() {
	}

	static Map<String, List<String>> of(String url) {
		Map<String, List<String>> params = new LinkedHashMap<>();
		String rawQuery = URI.create(url).getRawQuery();
		for (String pair : rawQuery.split("&")) {
			int equals = pair.indexOf('=');
			params.computeIfAbsent(decode(pair.substring(0, equals)), name -> new ArrayList<>())
				.add(decode(pair.substring(equals + 1)));
		}
		return params;
	}

	/** Base URL without the query. */
	static String base(String url) {
		return url.substring(0, url.indexOf('?'));
	}

	private static String decode(String value) {
		return URLDecoder.decode(value, StandardCharsets.UTF_8);
	}

}
