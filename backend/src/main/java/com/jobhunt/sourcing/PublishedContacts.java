package com.jobhunt.sourcing;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The published contacts {@code sourcing} keeps per posting, as the {@code contacts} retention job removes them (the
 * user's 90-day DPDP decision). The posting itself and its credits are never deleted (AD-17).
 */
public interface PublishedContacts {

	/**
	 * Deletes every contact the sources published for a posting. Joins the caller's transaction when there is one.
	 * @return how many were deleted; 0 when there were none or the posting does not exist
	 */
	int deletePublishedContacts(UUID postingId);

	/** Postings that have a published contact first seen before {@code cutoff}, oldest such contact first. */
	List<UUID> postingsWithPublishedContactsFirstSeenBefore(Instant cutoff);

	/**
	 * Deletes a posting's published contacts first seen before {@code cutoff}. Joins the caller's transaction when there
	 * is one.
	 * @return how many were deleted
	 */
	int deletePublishedContactsFirstSeenBefore(UUID postingId, Instant cutoff);

}
