package com.jobhunt.sourcing;

import java.time.Instant;

/**
 * Collects postings from every scheduled job source into the posting store (AD-2, AD-4, AD-15, AD-17). Called by the
 * {@code pipeline} Run's collection step.
 */
public interface PostingCollector {

	/**
	 * Fetches every source and stores what is new. Each source's batch is stored in its own transaction; a source
	 * that fails is reported with its error and leaves the others' results intact.
	 * @param runStart the Run's start, against which 24h eligibility is judged
	 */
	CollectionReport collect(Instant runStart);

}
