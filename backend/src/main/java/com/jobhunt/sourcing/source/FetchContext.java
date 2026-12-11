package com.jobhunt.sourcing.source;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Inputs for one fetch.
 * @param runStart the Run's start; adapters may use it to stop paging, never to decide eligibility
 * @param searchTerms the profile's search terms, in profile order
 * @param boards the watch list's active boards, for the ATS adapters (AD-2, AD-19); adapters never read the watch
 * list themselves
 * @param consumedMessageIds the {@code Message-ID}s of the alert emails already consumed, for the alerts source (AD-2,
 * AD-8); it never reads them from the store itself
 */
public record FetchContext(Instant runStart, List<String> searchTerms, List<WatchedBoard> boards,
		Set<String> consumedMessageIds) {

	public FetchContext {
		Objects.requireNonNull(runStart, "runStart");
		searchTerms = List.copyOf(searchTerms);
		boards = List.copyOf(boards);
		consumedMessageIds = Set.copyOf(consumedMessageIds);
	}

	/** A context with no consumed alert messages. */
	public FetchContext(Instant runStart, List<String> searchTerms, List<WatchedBoard> boards) {
		this(runStart, searchTerms, boards, Set.of());
	}

	/** A context with no watch-list boards and no consumed alert messages. */
	public FetchContext(Instant runStart, List<String> searchTerms) {
		this(runStart, searchTerms, List.of());
	}

	/** The boards of one ATS, in context order. */
	public List<WatchedBoard> boards(AtsType ats) {
		return boards.stream().filter(board -> board.ats() == ats).toList();
	}

}
