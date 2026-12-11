package com.jobhunt.sourcing;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A search over every stored posting, whatever its stage (CAP-19). Every criterion given must hold.
 * @param text matched, case-insensitively, as a substring of the title, company or location; {@code null} or blank
 * for any
 * @param sourceNames credit source names, any of which a posting must be credited to; empty for any
 * @param window the source's first-seen window: only postings first stored by one of {@code sourceNames} within it
 * (those a Run counted as new for that source); {@code null} for any time. Needs {@code sourceNames}.
 * @param stages stage matches, any of which a posting must meet; empty for any
 */
public record PostingSearch(String text, Set<String> sourceNames, Window window, List<StageMatch> stages) {

	public PostingSearch {
		sourceNames = Set.copyOf(sourceNames);
		stages = List.copyOf(stages);
		if (window != null && sourceNames.isEmpty()) {
			throw new IllegalArgumentException("A first-seen window needs source names");
		}
	}

	/** First seen from {@code from} to {@code to}, both inclusive. */
	public record Window(Instant from, Instant to) {

		public Window {
			Objects.requireNonNull(from, "from");
			Objects.requireNonNull(to, "to");
		}

	}

	/**
	 * A posting in {@code stage}, and, when given, dropped for {@code dropReason} and restored ({@code restoredAt} set)
	 * or not.
	 * @param dropReason {@code null} for any
	 * @param restored {@code null} for either
	 */
	public record StageMatch(Stage stage, DropReason dropReason, Boolean restored) {

		public StageMatch {
			Objects.requireNonNull(stage, "stage");
		}

		public static StageMatch of(Stage stage) {
			return new StageMatch(stage, null, null);
		}

	}

}
