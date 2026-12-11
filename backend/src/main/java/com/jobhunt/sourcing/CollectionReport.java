package com.jobhunt.sourcing;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * What one collection did, per source.
 * @param runStart the Run start eligibility was judged against
 * @param sources one result per source, in collection order
 */
public record CollectionReport(Instant runStart, List<SourceResult> sources) {

	public CollectionReport {
		Objects.requireNonNull(runStart, "runStart");
		sources = List.copyOf(sources);
	}

	/**
	 * @param source the source's name
	 * @param fetched postings the source returned
	 * @param inserted new postings stored (as {@code NEW} or {@code DROPPED(STALE)})
	 * @param eligible of {@code inserted}, those stored as {@code NEW}
	 * @param alreadySeen postings whose {@code (source_name, external_id)} was already stored
	 * @param duplicates postings matched to an existing posting from the last 30 days and credited to it
	 * @param skipped records the source could not map (missing id, title, company…)
	 * @param baseline whether this was the source's first successful collection, which stores everything as stale
	 * @param error why the source failed, or {@code null} when it succeeded; a failed source stores nothing
	 */
	public record SourceResult(String source, int fetched, int inserted, int eligible, int alreadySeen, int duplicates,
			int skipped, boolean baseline, String error) {

		public static SourceResult failed(String source, String error) {
			return new SourceResult(source, 0, 0, 0, 0, 0, 0, false, Objects.requireNonNull(error, "error"));
		}

		public boolean succeeded() {
			return error == null;
		}

	}

}
