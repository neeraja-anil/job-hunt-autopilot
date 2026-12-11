package com.jobhunt.sourcing.source;

/**
 * A scheduled job source (AD-2). Adapters only fetch and map, through platform {@code OutboundHttp} (or, for the
 * alert emails, {@code MailboxPort}): they never touch the database, the profile or the Clock. Everything they need arrives in the {@link FetchContext}.
 */
public interface JobSource {

	/** Stable key of this source, used for its baseline (AD-4) and in the collection report. */
	String name();

	/**
	 * Fetches the source's current postings.
	 * @throws SourceFetchException if the source cannot be read (HTTP error, network failure, bad JSON); a partial
	 * result is never returned
	 */
	FetchBatch fetch(FetchContext context);

	/**
	 * Whether the new postings this source brings are shown to the watch list ({@code WatchListService.notice}) once
	 * stored, as a pasted job's are: true for the alert emails (CAP-12, CAP-14), whose companies are otherwise unknown.
	 */
	default boolean feedsWatchList() {
		return false;
	}

}
