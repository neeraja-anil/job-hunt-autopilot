package com.jobhunt.sourcing;

/** The same job was being pasted at the same moment and this paste could not be stored; trying again succeeds. */
public class PastedPostingConflictException extends RuntimeException {

	public PastedPostingConflictException(String message, Throwable cause) {
		super(message, cause);
	}

}
