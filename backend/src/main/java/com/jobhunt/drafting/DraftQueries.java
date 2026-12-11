package com.jobhunt.drafting;

import java.util.Optional;
import java.util.UUID;

/** Read-only access to drafts, for the views {@code inbox} composes (AD-18). */
public interface DraftQueries {

	/** The posting's draft; empty when it has none. */
	Optional<PostingDraft> forPosting(UUID postingId);

}
