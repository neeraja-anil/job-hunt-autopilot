package com.jobhunt.inbox.postings;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Optional;

/**
 * The morning view's lists. Each lists postings first seen within its window before now:
 * <ul>
 * <li>{@code today} (the home view): qualifying, first seen in the last 24 hours;</li>
 * <li>{@code week}: qualifying, first seen in the last 7 days;</li>
 * <li>{@code below}: {@code DROPPED(BELOW_THRESHOLD)}, first seen in the last 7 days;</li>
 * <li>{@code dismissed}: {@code DROPPED(USER_DISMISSED)}, first seen in the last 7 days.</li>
 * </ul>
 * Qualifying is {@code SCORED}, {@code PRELIM_SCORED}, {@code CONTACTS_READY} or {@code DRAFTED}. Today and week also
 * list restored postings still {@code NEW}, waiting for a Run to score them.
 */
enum InboxView {

	TODAY("today", Duration.ofHours(24)),

	WEEK("week", Duration.ofDays(7)),

	BELOW("below", Duration.ofDays(7)),

	DISMISSED("dismissed", Duration.ofDays(7));

	/** Every list's order: score, highest first and no score last, then newest first seen, then id. */
	static final Comparator<InboxPosting> ORDER = Comparator
		.comparing(InboxPosting::score, Comparator.nullsLast(Comparator.<Integer>reverseOrder()))
		.thenComparing(posting -> posting.firstSeenAt().toInstant(), Comparator.reverseOrder())
		.thenComparing(InboxPosting::id);

	private final String param;

	private final Duration window;

	InboxView(String param, Duration window) {
		this.param = param;
		this.window = window;
	}

	/** The {@code view} query parameter's value. */
	String param() {
		return param;
	}

	/** The earliest first-seen time the list includes, at {@code now}. */
	Instant since(Instant now) {
		return now.minus(window);
	}

	static Optional<InboxView> parse(String param) {
		return Arrays.stream(values()).filter(view -> view.param.equals(param)).findFirst();
	}

}
