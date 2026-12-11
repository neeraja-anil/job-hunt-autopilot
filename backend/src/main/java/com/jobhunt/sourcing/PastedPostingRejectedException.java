package com.jobhunt.sourcing;

/** A pasted job or description that cannot be stored: a required field is missing, or a field is invalid. */
public class PastedPostingRejectedException extends RuntimeException {

	public PastedPostingRejectedException(String message) {
		super(message);
	}

}
