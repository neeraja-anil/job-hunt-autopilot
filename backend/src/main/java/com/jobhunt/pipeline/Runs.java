package com.jobhunt.pipeline;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Starts Runs (AD-13). At most one Run executes at a time, guarded by one Postgres lock. A Run executes in the
 * background: these methods return as soon as it is started or queued.
 */
public interface Runs {

	/**
	 * Starts a full Run now, unless one is active.
	 * @return the new Run's id, or empty when a Run is active (the lock is held), in which case nothing starts
	 */
	Optional<UUID> startFull(RunTrigger trigger);

	/**
	 * Queues a targeted Run over the given postings. It waits for any active Run to finish, then runs with no
	 * collection step. Its row is stored when it starts.
	 * @return the id the Run will have
	 * @throws IllegalArgumentException if {@code postingIds} is empty
	 */
	UUID startTargeted(Collection<UUID> postingIds, RunTrigger trigger);

}
