package com.jobhunt.tracking;

import java.util.Optional;
import java.util.UUID;

/** Read-only access to applications, for the views {@code inbox} composes (AD-18). Removed applications never show. */
public interface Applications {

	/**
	 * The posting's application: its open one when it has one, otherwise its latest (newest applied, then newest
	 * created); empty when it has none, or only removed ones.
	 */
	Optional<PostingApplication> forPosting(UUID postingId);

}
