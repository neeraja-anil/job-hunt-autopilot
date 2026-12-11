package com.jobhunt.platform.mail;

import java.time.Instant;

/**
 * A job-alert email read from the mailbox.
 * @param messageId the RFC 5322 {@code Message-ID}, used to track processed messages (AD-2, AD-8)
 * @param from the sender address
 * @param subject the subject line
 * @param receivedAt when the mailbox received it
 * @param htmlBody the HTML part, or {@code null}
 * @param textBody the plain-text part, or {@code null}
 */
public record MailboxMessage(String messageId, String from, String subject, Instant receivedAt, String htmlBody,
		String textBody) {
}
