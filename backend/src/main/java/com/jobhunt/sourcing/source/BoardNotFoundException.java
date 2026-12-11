package com.jobhunt.sourcing.source;

/** The ATS answered 404: no board has that token. */
public class BoardNotFoundException extends SourceFetchException {

	public BoardNotFoundException(String message) {
		super(message);
	}

}
