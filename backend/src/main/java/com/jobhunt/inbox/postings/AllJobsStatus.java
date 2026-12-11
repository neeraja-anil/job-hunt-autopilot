package com.jobhunt.inbox.postings;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.PostingSearch.StageMatch;
import com.jobhunt.sourcing.Stage;

/**
 * The All jobs view's status filter (CAP-19), each a set of stages:
 * <ul>
 * <li>{@code qualified}: a qualifying stage, or restored and waiting to be scored ({@code NEW} with a restore);</li>
 * <li>{@code below}, {@code too-old}, {@code excluded}, {@code dismissed}: {@code DROPPED} for
 * {@code BELOW_THRESHOLD}, {@code STALE}, {@code EXCLUDED} or {@code USER_DISMISSED};</li>
 * <li>{@code applied}: {@code APPLIED};</li>
 * <li>{@code processing}: {@code NEW} (not restored) or {@code NEEDS_ATTENTION}.</li>
 * </ul>
 */
enum AllJobsStatus {

	QUALIFIED("qualified", Stream
		.concat(Arrays.stream(Stage.values()).filter(Stage::qualifying).map(StageMatch::of),
				Stream.of(new StageMatch(Stage.NEW, null, true)))
		.toList()),

	BELOW_THRESHOLD("below", dropped(DropReason.BELOW_THRESHOLD)),

	TOO_OLD("too-old", dropped(DropReason.STALE)),

	EXCLUDED("excluded", dropped(DropReason.EXCLUDED)),

	DISMISSED("dismissed", dropped(DropReason.USER_DISMISSED)),

	APPLIED("applied", List.of(StageMatch.of(Stage.APPLIED))),

	PROCESSING("processing",
			List.of(new StageMatch(Stage.NEW, null, false), StageMatch.of(Stage.NEEDS_ATTENTION)));

	private final String param;

	private final List<StageMatch> stages;

	AllJobsStatus(String param, List<StageMatch> stages) {
		this.param = param;
		this.stages = stages;
	}

	/** The {@code status} query parameter's value. */
	String param() {
		return param;
	}

	/** The stages a posting with this status is in, any one of which it meets. */
	List<StageMatch> stages() {
		return stages;
	}

	static Optional<AllJobsStatus> parse(String param) {
		return Arrays.stream(values()).filter(status -> status.param.equals(param)).findFirst();
	}

	private static List<StageMatch> dropped(DropReason reason) {
		return List.of(new StageMatch(Stage.DROPPED, reason, null));
	}

}
