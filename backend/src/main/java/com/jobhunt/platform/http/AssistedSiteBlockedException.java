package com.jobhunt.platform.http;

import java.net.URI;

/** A request or redirect hop targeted an assisted-only site (AD-9). Thrown before any connection is opened. */
public class AssistedSiteBlockedException extends OutboundHttpException {

	private final String host;

	private final URI uri;

	public AssistedSiteBlockedException(String host, URI uri) {
		super("Refusing automated request to assisted-only site '" + host + "' (" + uri + ")");
		this.host = host;
		this.uri = uri;
	}

	public String host() {
		return host;
	}

	public URI uri() {
		return uri;
	}

}
