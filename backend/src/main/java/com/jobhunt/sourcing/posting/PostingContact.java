package com.jobhunt.sourcing.posting;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.UUID;

import com.jobhunt.sourcing.ContactKind;
import com.jobhunt.sourcing.source.PublishedContact;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A contact a source published for a posting (AD-2), stored against the canonical posting for the {@code contacts}
 * step (AD-20). {@code (posting_id, kind, value)} is unique. Never changes; sourcing never renders it, and exposes it
 * only to the contacts step's claim ({@link com.jobhunt.sourcing.PostingClaims#claimScored}). The contacts retention
 * job deletes it 90 days after the posting's last contact activity.
 */
@Entity
@Table(name = "sourcing_posting_contact")
class PostingContact {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "posting_id", nullable = false, updatable = false)
	private UUID postingId;

	@Column(name = "source_name", nullable = false, updatable = false, columnDefinition = "text")
	private String sourceName;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, columnDefinition = "text")
	private ContactKind kind;

	/** {@code value} in the table; named apart from JPQL's {@code VALUE} keyword. */
	@Column(name = "value", nullable = false, updatable = false, columnDefinition = "text")
	private String contactValue;

	@Column(name = "first_seen_at", nullable = false, updatable = false)
	private Instant firstSeenAt;

	/** First seen first, then emails before phones, then by value: the order the contacts step records them in. */
	static final Comparator<PostingContact> ORDER = Comparator.comparing((PostingContact contact) -> contact.firstSeenAt)
		.thenComparing(contact -> contact.kind)
		.thenComparing(contact -> contact.contactValue);

	protected PostingContact() {
	}

	PostingContact(UUID postingId, String sourceName, PublishedContact contact, Instant firstSeenAt) {
		this.postingId = postingId;
		this.sourceName = sourceName;
		this.kind = contact.kind();
		this.contactValue = contact.value();
		this.firstSeenAt = firstSeenAt.truncatedTo(ChronoUnit.MICROS);
	}

	String sourceName() {
		return sourceName;
	}

	ContactKind kind() {
		return kind;
	}

	String value() {
		return contactValue;
	}

}
