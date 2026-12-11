package com.jobhunt.sourcing.posting;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.jobhunt.sourcing.source.ConsumedMessage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A job-alert email the {@code alerts} source consumed (AD-2): stored with the postings parsed from it, in one
 * transaction, so it is never read again. Only its {@code Message-ID} and what was found; never its body or addresses.
 */
@Entity
@Table(name = "sourcing_alert_message")
class AlertMessage {

	@Id
	@Column(name = "message_id", columnDefinition = "text")
	private String messageId;

	@Column(name = "site", nullable = false, updatable = false, columnDefinition = "text")
	private String site;

	@Column(name = "received_at", nullable = false, updatable = false)
	private Instant receivedAt;

	@Column(name = "postings_found", nullable = false, updatable = false)
	private int postingsFound;

	@Column(name = "consumed_at", nullable = false, updatable = false)
	private Instant consumedAt;

	protected AlertMessage() {
	}

	AlertMessage(ConsumedMessage message, Instant consumedAt) {
		this.messageId = message.messageId();
		this.site = message.site();
		this.receivedAt = message.receivedAt().truncatedTo(ChronoUnit.MICROS);
		this.postingsFound = message.postingsFound();
		this.consumedAt = consumedAt.truncatedTo(ChronoUnit.MICROS);
	}

}
