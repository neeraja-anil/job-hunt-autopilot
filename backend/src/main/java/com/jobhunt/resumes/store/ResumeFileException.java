package com.jobhunt.resumes.store;

/** A stored resume file cannot be served as the version it should be. */
public abstract sealed class ResumeFileException extends RuntimeException
		permits ResumeFileException.Missing, ResumeFileException.Corrupt {

	ResumeFileException(String message, Throwable cause) {
		super(message, cause);
	}

	/** The file is not in the store. */
	public static final class Missing extends ResumeFileException {

		Missing(String message) {
			super(message, null);
		}

	}

	/** The file is there but its bytes no longer hash to its name, or it cannot be read. */
	public static final class Corrupt extends ResumeFileException {

		Corrupt(String message, Throwable cause) {
			super(message, cause);
		}

	}

}
