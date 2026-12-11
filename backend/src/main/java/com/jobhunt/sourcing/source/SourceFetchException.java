package com.jobhunt.sourcing.source;

/** A source could not be read: an HTTP error status, a network failure, or a response that is not the expected JSON. */
public class SourceFetchException extends RuntimeException {

	public SourceFetchException(String message) {
		super(message);
	}

	public SourceFetchException(String message, Throwable cause) {
		super(message, cause);
	}

}
