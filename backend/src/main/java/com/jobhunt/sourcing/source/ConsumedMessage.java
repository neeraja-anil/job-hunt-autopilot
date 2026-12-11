package com.jobhunt.sourcing.source;

import java.time.Instant;
import java.util.Objects;

/**
 * An alert email a fetch read (AD-2): its {@code Message-ID}, never its body or addresses.
 * @param messageId the RFC 5322 {@code Message-ID}
 * @param site the site that sent it ({@code linkedin}, {@code indeed} or {@code naukri})
 * @param receivedAt when the mailbox received it
 * @param postingsFound the jobs parsed from it; 0 when none was recognized
 */
public record ConsumedMessage(String messageId, String site, Instant receivedAt, int postingsFound) {

	public ConsumedMessage {
		if (messageId == null || messageId.isBlank()) {
			throw new IllegalArgumentException("messageId must not be blank");
		}
		if (site == null || site.isBlank()) {
			throw new IllegalArgumentException("site must not be blank");
		}
		Objects.requireNonNull(receivedAt, "receivedAt");
		if (postingsFound < 0) {
			throw new IllegalArgumentException("postingsFound must not be negative");
		}
	}

}
