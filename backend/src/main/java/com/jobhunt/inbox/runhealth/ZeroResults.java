package com.jobhunt.inbox.runhealth;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.jobhunt.pipeline.RunSummary;
import com.jobhunt.pipeline.RunSummary.RunSourceSummary;

/**
 * The zero-results rule (AD-22): flags each source whose fetched count was 0 on each of the last two finished full
 * Runs, such as a source whose page layout changed so that it silently returns nothing.
 */
final class ZeroResults {

	/** How many consecutive finished full Runs a source must fetch nothing on to be flagged. */
	static final int RUNS = 2;

	private ZeroResults() {
	}

	/**
	 * @param lastFinishedFullRuns the most recent finished full Runs that stored per-source results, newest first; only
	 * the first {@value #RUNS} count
	 * @return the flagged sources' names, sorted; none when there are fewer than {@value #RUNS} Runs
	 */
	static List<String> flagged(List<RunSummary> lastFinishedFullRuns) {
		if (lastFinishedFullRuns.size() < RUNS) {
			return List.of();
		}
		Set<String> flagged = new TreeSet<>(zeroFetched(lastFinishedFullRuns.getFirst()));
		lastFinishedFullRuns.subList(1, RUNS).forEach(run -> flagged.retainAll(zeroFetched(run)));
		return List.copyOf(flagged);
	}

	private static Set<String> zeroFetched(RunSummary run) {
		return run.sources()
			.stream()
			.filter(source -> source.fetched() == 0)
			.map(RunSourceSummary::source)
			.collect(Collectors.toSet());
	}

}
