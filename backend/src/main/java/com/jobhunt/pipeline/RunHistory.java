package com.jobhunt.pipeline;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read-only view of stored Runs, for run health (AD-18, AD-22). */
public interface RunHistory {

	/** The most recently started full Run, finished or not. */
	Optional<RunSummary> lastFullRun();

	/** One Run, full or targeted, with its start, finish and per-source results; empty when there is none with that id. */
	Optional<RunSummary> find(UUID runId);

	/** Whether any Run is executing now. */
	boolean anyRunning();

	/**
	 * The most recent full Runs that have finished (any status but {@link RunStatus#RUNNING}) with per-source results,
	 * newest first. A Run whose collection stored no source rows (it threw) is left out.
	 * @param limit how many at most
	 */
	List<RunSummary> lastFinishedFullRuns(int limit);

}
