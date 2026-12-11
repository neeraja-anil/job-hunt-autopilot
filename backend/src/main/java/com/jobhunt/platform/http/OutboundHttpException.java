package com.jobhunt.platform.http;

/** An outbound HTTP request could not be completed. */
public class OutboundHttpException extends RuntimeException {

	public OutboundHttpException(String message) {
		super(message);
	}

	public OutboundHttpException(String message, Throwable cause) {
		super(message, cause);
	}

}
