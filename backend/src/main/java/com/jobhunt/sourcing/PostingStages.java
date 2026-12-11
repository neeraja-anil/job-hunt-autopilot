package com.jobhunt.sourcing;

import java.util.Optional;
import java.util.UUID;

/**
 * The only way a posting's stage changes (AD-3). Every operation is a compare-and-set: one {@code UPDATE} guarded by
 * the expected current state, returning {@code false} and changing nothing when that state no longer holds.
 */
public interface PostingStages {

	/**
	 * Moves a posting from {@code expectedFrom} to {@code to}.
	 * @return {@code true} if the posting was in {@code expectedFrom} and is now in {@code to}; {@code false} if it
	 * does not exist or is in another stage
	 * @throws IllegalStageTransitionException if AD-3 does not allow the transition, if {@code to} is
	 * {@link Stage#DROPPED} (use {@link #drop}), for {@code PRELIM_SCORED -> NEW} (use
	 * {@link #attachFullDescription}), or for {@code DROPPED -> NEW} (use {@link #restore})
	 */
	boolean advanceStage(UUID postingId, Stage expectedFrom, Stage to);

	/**
	 * Drops a posting that is in {@code expectedFrom}, recording why (AD-16).
	 * @return {@code true} if the posting was in {@code expectedFrom} and is now dropped
	 * @throws IllegalStageTransitionException if {@code expectedFrom} is terminal
	 */
	boolean drop(UUID postingId, Stage expectedFrom, DropReason reason);

	/**
	 * The user's Restore: moves a {@link Stage#DROPPED} posting to {@link Stage#NEW}, marks it restored (a new
	 * {@code restored_at}, from the platform clock) and starts its attempts over. A restored posting then qualifies
	 * whatever its score (see {@link PostingForScoring#restored()}). The mark lasts until the posting leaves
	 * {@code NEW}: every stage change out of {@code NEW} clears {@code restored_at}. Restore is exempt from the 24h rule (AD-4):
	 * {@code first_seen_at} is unchanged.
	 * @return {@code true} if the posting was dropped and is now {@code NEW}; {@code false} if it does not exist or is
	 * in another stage
	 */
	boolean restore(UUID postingId);

	/**
	 * Moves a posting to {@link Stage#APPLIED} from whatever non-terminal stage it is in now, by compare-and-set
	 * (AD-3, AD-5): the one {@code UPDATE} is guarded by the posting being non-terminal. Called by {@code tracking} when
	 * an application is linked to the posting. A terminal posting ({@code APPLIED}, {@code DROPPED},
	 * {@code NEEDS_ATTENTION}) is left unchanged. Joins the caller's transaction when there is one.
	 * @return {@code true} if the posting was non-terminal and is now {@code APPLIED}; {@code false} if it does not
	 * exist or is terminal
	 */
	boolean markApplied(UUID postingId);

	/**
	 * Gives a posting that has no description its full description. A {@link Stage#PRELIM_SCORED} posting goes back
	 * to {@link Stage#NEW} so it is scored again on the full text; any other stage is unchanged.
	 * @return {@code true} if the description was attached; {@code false} if the posting does not exist or already
	 * has a description
	 */
	boolean attachFullDescription(UUID postingId, String description);

	/**
	 * As {@link #attachFullDescription}, for a posting that is {@link Stage#PRELIM_SCORED} now: one compare-and-set
	 * guarded by the stage and the missing description, moving it to {@link Stage#NEW}. Any other posting is unchanged.
	 * @return {@code true} if the posting was preliminary with no description, and now has it and is {@code NEW}
	 */
	boolean attachFullDescriptionIfPreliminary(UUID postingId, String description);

	/**
	 * Records a failed step attempt on a posting in {@code expectedFrom} (AD-3): {@code attempts} goes up by one and
	 * {@code last_error} is set, leaving the stage unchanged, except that the {@value #MAX_ATTEMPTS}th failure moves
	 * the posting to {@link Stage#NEEDS_ATTENTION}. Joins the caller's transaction when there is one.
	 * @param error why the attempt failed
	 * @return the attempts and stage after recording, or empty if the posting does not exist or is in another stage
	 * @throws IllegalStageTransitionException if {@code expectedFrom} is terminal
	 */
	Optional<RecordedFailure> recordFailure(UUID postingId, Stage expectedFrom, String error);

	/** Failed attempts after which a posting needs the user's attention. */
	int MAX_ATTEMPTS = 3;

	/**
	 * @param attempts failed attempts now recorded
	 * @param stage the posting's stage now: unchanged, or {@link Stage#NEEDS_ATTENTION}
	 */
	record RecordedFailure(int attempts, Stage stage) {
	}

}
