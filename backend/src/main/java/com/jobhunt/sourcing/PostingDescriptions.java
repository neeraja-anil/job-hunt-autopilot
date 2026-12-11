package com.jobhunt.sourcing;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Redaction of a posting's description, for the {@code contacts} retention job only: it removes the contact details
 * the description carries in plain text once they are past retention. No other change to a description goes through
 * here; descriptions otherwise only arrive ({@link PostingStages#attachFullDescription}). Every redaction records when
 * it was done ({@code description_redacted_at}, from the platform clock).
 */
public interface PostingDescriptions {

	/**
	 * Replaces a posting's description with {@code redactor} applied to it, in one transaction holding the row, and
	 * marks it redacted. A posting with no description is left alone. Joins the caller's transaction when there is
	 * one.
	 * @return {@code true} if the description changed
	 */
	boolean redactDescription(UUID postingId, UnaryOperator<String> redactor);

	/** Postings first seen before {@code cutoff} whose description was never redacted, oldest first. */
	List<UUID> unredactedFirstSeenBefore(Instant cutoff);

	/**
	 * As {@link #redactDescription}, only when the posting, its row locked, is still first seen before {@code cutoff}
	 * with a description never redacted.
	 * @return {@code true} if it was redacted (marked, whether or not the text changed)
	 */
	boolean redactIfUnredactedFirstSeenBefore(UUID postingId, Instant cutoff, UnaryOperator<String> redactor);

}
