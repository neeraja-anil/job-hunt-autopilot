package com.jobhunt.platform.http;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Delegates to the test's current {@link FakeOutboundHttp}; there is never a real client behind it. */
public final class SwitchableHttp implements OutboundHttp {

	private final AtomicReference<OutboundHttp> delegate = new AtomicReference<>(new FakeOutboundHttp());

	public void use(OutboundHttp fake) {
		delegate.set(fake);
	}

	@Override
	public OutboundResponse get(URI uri, Map<String, String> headers) {
		return delegate.get().get(uri, headers);
	}

}
