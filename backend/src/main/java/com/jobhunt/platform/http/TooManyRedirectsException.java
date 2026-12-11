package com.jobhunt.platform.http;

import java.net.URI;

/** More than {@value OutboundHttp#MAX_REDIRECTS} redirects were returned. */
public class TooManyRedirectsException extends OutboundHttpException {

	public TooManyRedirectsException(URI original, int redirects) {
		super("Stopped after " + redirects + " redirects starting from " + original);
	}

}
