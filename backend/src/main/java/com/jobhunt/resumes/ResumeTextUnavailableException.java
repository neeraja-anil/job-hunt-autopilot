package com.jobhunt.resumes;

/** A resume version exists but its stored file cannot be read as that version (missing, or changed on disk). */
public class ResumeTextUnavailableException extends RuntimeException {

	public ResumeTextUnavailableException(String message, Throwable cause) {
		super(message, cause);
	}

}
