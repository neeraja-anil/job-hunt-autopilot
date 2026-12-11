package com.jobhunt.platform.mail;

/**
 * The mailbox could not be read: not set up, a refused login, a missing label or a connection failure. The message is
 * meant for the Run's health row: it never holds the user's address, the app password or any email content.
 */
public class MailboxException extends RuntimeException {

	public MailboxException(String message) {
		super(message);
	}

	public MailboxException(String message, Throwable cause) {
		super(message, cause);
	}

}
