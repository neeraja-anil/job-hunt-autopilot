package com.jobhunt.scoring;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** Read-only access to stored scores, for the views {@code inbox} composes (AD-18). */
public interface ScoreQueries {

	/** The stored score of each of {@code postingIds}; a posting with no score row has no entry. */
	Map<UUID, PostingScore> scoresFor(Collection<UUID> postingIds);

}
