package com.jobhunt.sourcing.posting;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.UnaryOperator;

import com.jobhunt.sourcing.PostingDescriptions;
import com.jobhunt.sourcing.PublishedContacts;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link PublishedContacts} on {@code sourcing_posting_contact}, and {@link PostingDescriptions}: the retention job's
 * deletes and redactions.
 */
@Service
class PublishedContactService implements PublishedContacts, PostingDescriptions {

	private final PostingContactRepository contacts;

	private final PostingRepository postings;

	private final Clock clock;

	PublishedContactService(PostingContactRepository contacts, PostingRepository postings, Clock clock) {
		this.contacts = contacts;
		this.postings = postings;
		this.clock = clock;
	}

	@Override
	@Transactional
	public int deletePublishedContacts(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return contacts.deleteByPostingId(postingId);
	}

	@Override
	@Transactional(readOnly = true)
	public List<UUID> postingsWithPublishedContactsFirstSeenBefore(Instant cutoff) {
		Objects.requireNonNull(cutoff, "cutoff");
		return contacts.postingIdsFirstSeenBefore(cutoff);
	}

	@Override
	@Transactional
	public int deletePublishedContactsFirstSeenBefore(UUID postingId, Instant cutoff) {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(cutoff, "cutoff");
		return contacts.deleteByPostingIdFirstSeenBefore(postingId, cutoff);
	}

	@Override
	@Transactional
	public boolean redactDescription(UUID postingId, UnaryOperator<String> redactor) {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(redactor, "redactor");
		return postings.lockDescription(postingId)
			.map(description -> redact(postingId, description, redactor))
			.orElse(false);
	}

	@Override
	@Transactional(readOnly = true)
	public List<UUID> unredactedFirstSeenBefore(Instant cutoff) {
		Objects.requireNonNull(cutoff, "cutoff");
		return postings.unredactedFirstSeenBefore(cutoff);
	}

	@Override
	@Transactional
	public boolean redactIfUnredactedFirstSeenBefore(UUID postingId, Instant cutoff, UnaryOperator<String> redactor) {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(cutoff, "cutoff");
		Objects.requireNonNull(redactor, "redactor");
		return postings.lockUnredactedDescription(postingId, cutoff).map(description -> {
			redact(postingId, description, redactor);
			return true;
		}).orElse(false);
	}

	/** Writes the redacted description and marks it redacted; {@code true} if the text changed. */
	private boolean redact(UUID postingId, String description, UnaryOperator<String> redactor) {
		String redacted = redactor.apply(description);
		String stored = redacted == null ? description : redacted;
		postings.redactDescription(postingId, stored, clock.instant().truncatedTo(ChronoUnit.MICROS));
		return !stored.equals(description);
	}

}
