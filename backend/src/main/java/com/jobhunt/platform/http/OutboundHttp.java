package com.jobhunt.platform.http;

import java.net.URI;
import java.util.Map;

/**
 * The only way the application makes outbound HTTP requests (AD-1). Implementations refuse any request, initial
 * or redirect hop, whose host belongs to an assisted-only site (AD-9), follow at most
 * {@value #MAX_REDIRECTS} redirects, and accept only {@code http} and {@code https}.
 */
public interface OutboundHttp {

	int MAX_REDIRECTS = 5;

	/**
	 * Performs a GET request, following redirects.
	 * @throws AssistedSiteBlockedException if the URL or any redirect targets an assisted-only site
	 * @throws TooManyRedirectsException if more than {@value #MAX_REDIRECTS} redirects are returned
	 * @throws OutboundHttpException on any other failure (I/O, invalid URL, unsupported scheme)
	 */
	OutboundResponse get(URI uri, Map<String, String> headers);

	default OutboundResponse get(URI uri) {
		return get(uri, Map.of());
	}

}
