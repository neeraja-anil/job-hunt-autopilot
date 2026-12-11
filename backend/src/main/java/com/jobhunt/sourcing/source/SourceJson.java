package com.jobhunt.sourcing.source;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Map;
import java.util.regex.Pattern;

import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.platform.http.OutboundHttpException;
import com.jobhunt.platform.http.OutboundResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Fetching a source's JSON through platform {@link OutboundHttp}, and reading its fields leniently. */
final class SourceJson {

	/** Sent on every source request. Never the user's email: no source needs it. */
	static final String USER_AGENT = "job-hunt-autopilot (personal job search)";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private SourceJson() {
	}

	/**
	 * GETs {@code uri} and parses the body as a JSON object.
	 * @throws SourceFetchException on a network failure, a non-2xx status, or a body that is not a JSON object
	 */
	static JsonNode getObject(OutboundHttp http, String source, URI uri, Map<String, String> headers) {
		JsonNode root = getJson(http, source, uri, headers);
		if (!root.isObject()) {
			throw new SourceFetchException(source + " returned JSON that is not an object for " + uri);
		}
		return root;
	}

	/**
	 * GETs {@code uri} and parses the body as JSON of any shape.
	 * @throws BoardNotFoundException on HTTP 404
	 * @throws SourceFetchException on a network failure, another non-2xx status, or a body that is not JSON
	 */
	static JsonNode getJson(OutboundHttp http, String source, URI uri, Map<String, String> headers) {
		OutboundResponse response;
		try {
			response = http.get(uri, headers);
		}
		catch (OutboundHttpException ex) {
			throw new SourceFetchException(source + " request failed: " + ex.getMessage(), ex);
		}
		if (response.statusCode() == 404) {
			throw new BoardNotFoundException(source + " returned HTTP 404 for " + uri);
		}
		if (response.statusCode() < 200 || response.statusCode() > 299) {
			throw new SourceFetchException(source + " returned HTTP " + response.statusCode() + " for " + uri);
		}
		JsonNode root;
		try {
			root = JSON.readTree(response.bodyAsString());
		}
		catch (JacksonException ex) {
			throw new SourceFetchException(source + " returned a body that is not JSON for " + uri, ex);
		}
		if (root == null || root.isMissingNode() || root.isNull()) {
			throw new SourceFetchException(source + " returned an empty body for " + uri);
		}
		return root;
	}

	/** The {@code field} array of {@code root}. */
	static JsonNode requireArray(JsonNode root, String field, String source, URI uri) {
		JsonNode array = root.path(field);
		if (!array.isArray()) {
			throw new SourceFetchException(source + " response has no '" + field + "' array for " + uri);
		}
		return array;
	}

	/** C0 control characters other than tab, LF and CR. Postgres {@code text} rejects U+0000 outright. */
	private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]");

	/**
	 * A string or number field as trimmed text, without C0 control characters other than tab, LF and CR;
	 * {@code null} when absent, {@code null} or blank.
	 */
	static String text(JsonNode node, String field) {
		JsonNode value = node.path(field);
		if (value.isString() || value.isNumber()) {
			String text = CONTROL.matcher(value.asString()).replaceAll("").strip();
			return text.isEmpty() ? null : text;
		}
		return null;
	}

	/** A number field, or a string holding a number; {@code null} otherwise. */
	static BigDecimal decimal(JsonNode node, String field) {
		JsonNode value = node.path(field);
		if (value.isNumber()) {
			return value.decimalValue();
		}
		if (value.isString()) {
			try {
				return new BigDecimal(value.asString().strip().replace(",", ""));
			}
			catch (NumberFormatException ex) {
				return null;
			}
		}
		return null;
	}

}
