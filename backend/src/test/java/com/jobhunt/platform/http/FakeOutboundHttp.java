package com.jobhunt.platform.http;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * In-memory {@link OutboundHttp} for tests: no network. Applies the same scheme, host and assisted-site checks as
 * {@link JdkOutboundHttp}, so code under test cannot depend on a URL the real client would refuse.
 */
public class FakeOutboundHttp implements OutboundHttp {

	private final Map<URI, OutboundResponse> responses = new HashMap<>();

	private final List<URI> requested = new ArrayList<>();

	public FakeOutboundHttp respond(String uri, int status, String body) {
		URI target = URI.create(uri);
		responses.put(target, new OutboundResponse(target, status, Map.of("content-type", List.of("text/plain; charset=utf-8")),
				body.getBytes(StandardCharsets.UTF_8)));
		return this;
	}

	@Override
	public OutboundResponse get(URI uri, Map<String, String> headers) {
		JdkOutboundHttp.requireFetchable(uri);
		requested.add(uri);
		OutboundResponse response = responses.get(uri);
		if (response == null) {
			throw new OutboundHttpException("FakeOutboundHttp has no response for " + uri);
		}
		return response;
	}

	public List<URI> requested() {
		return List.copyOf(requested);
	}

}
