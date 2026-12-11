package com.jobhunt.scoring;

import java.util.Collection;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The scoring step's work (CAP-2): takes {@code NEW} postings one at a time, each in its own transaction that claims
 * the posting ({@code FOR UPDATE SKIP LOCKED}), applies the deterministic profile prefilter, asks the engine in force
 * ({@link ScoringEngines}: Claude, or the free keyword engine) for a full or preliminary score when the prefilter keeps
 * it, stores the score and decides {@code SCORED}, {@code PRELIM_SCORED} or {@code DROPPED}, all before the
 * transaction commits (AD-3, AD-16). The rules below on calls and keys apply to the Claude engine only.
 * <ul>
 * <li>A Claude failure records a failed attempt and leaves the posting {@code NEW}; the third moves it to
 * {@code NEEDS_ATTENTION}. The step goes on with the next posting.</li>
 * <li>Once {@code jobhunt.scoring.max-llm-calls-per-run} calls are made, no more go to Claude: the prefilter still
 * drops what it can, and the rest stay {@code NEW}.</li>
 * <li>Without an API key the prefilter still runs; postings that need Claude stay {@code NEW}, no attempt counted.</li>
 * </ul>
 */
public interface PostingScoring {

	/**
	 * Scores every {@code NEW} posting, oldest first seen first.
	 * @param onAttempt called after each posting attempt, once its transaction has ended
	 */
	ScoringReport scoreAllNew(Consumer<ScoringAttempt> onAttempt);

	/**
	 * Scores those of {@code postingIds} that are {@code NEW} (a targeted Run); the others are left alone.
	 * @param onAttempt called after each posting attempt, once its transaction has ended
	 */
	ScoringReport scoreNew(Collection<UUID> postingIds, Consumer<ScoringAttempt> onAttempt);

}
