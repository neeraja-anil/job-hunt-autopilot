package com.jobhunt.sourcing.posting;

import static com.jobhunt.sourcing.Stage.APPLIED;
import static com.jobhunt.sourcing.Stage.CONTACTS_READY;
import static com.jobhunt.sourcing.Stage.DRAFTED;
import static com.jobhunt.sourcing.Stage.DROPPED;
import static com.jobhunt.sourcing.Stage.NEEDS_ATTENTION;
import static com.jobhunt.sourcing.Stage.NEW;
import static com.jobhunt.sourcing.Stage.PRELIM_SCORED;
import static com.jobhunt.sourcing.Stage.SCORED;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import com.jobhunt.sourcing.IllegalStageTransitionException;
import com.jobhunt.sourcing.Stage;

/**
 * The AD-3 transition table:
 * <ul>
 * <li>{@code NEW -> SCORED | PRELIM_SCORED}</li>
 * <li>{@code PRELIM_SCORED -> NEW}, only via {@code attachFullDescription}</li>
 * <li>{@code SCORED -> CONTACTS_READY}, {@code CONTACTS_READY -> DRAFTED}</li>
 * <li>any non-terminal {@code -> DROPPED} (only via {@code drop}) {@code | APPLIED | NEEDS_ATTENTION}</li>
 * <li>{@code DROPPED -> NEW} (Restore, only via {@code restore}), {@code NEEDS_ATTENTION -> NEW} (Retry)</li>
 * </ul>
 */
final class StageTransitions {

	private static final Map<Stage, Set<Stage>> ALLOWED = new EnumMap<>(Stage.class);

	static {
		for (Stage stage : Stage.values()) {
			ALLOWED.put(stage, EnumSet.noneOf(Stage.class));
		}
		ALLOWED.get(NEW).addAll(Set.of(SCORED, PRELIM_SCORED));
		ALLOWED.get(PRELIM_SCORED).add(NEW);
		ALLOWED.get(SCORED).add(CONTACTS_READY);
		ALLOWED.get(CONTACTS_READY).add(DRAFTED);
		for (Stage stage : Stage.values()) {
			if (!stage.terminal()) {
				ALLOWED.get(stage).addAll(Set.of(DROPPED, APPLIED, NEEDS_ATTENTION));
			}
		}
		ALLOWED.get(DROPPED).add(NEW);
		ALLOWED.get(NEEDS_ATTENTION).add(NEW);
	}

	private StageTransitions() {
	}

	/** Whether AD-3 allows {@code from -> to} through any operation. */
	static boolean allowed(Stage from, Stage to) {
		return ALLOWED.get(from).contains(to);
	}

	/** Checks a transition requested through {@code advanceStage}. */
	static void requireAdvance(Stage from, Stage to) {
		if (to == DROPPED) {
			throw new IllegalStageTransitionException(from, to, "dropping goes through drop(id, expectedFrom, reason)");
		}
		if (from == PRELIM_SCORED && to == NEW) {
			throw new IllegalStageTransitionException(from, to, "only attachFullDescription moves PRELIM_SCORED to NEW");
		}
		if (from == DROPPED && to == NEW) {
			throw new IllegalStageTransitionException(from, to, "only restore moves DROPPED to NEW");
		}
		if (!allowed(from, to)) {
			throw new IllegalStageTransitionException(from, to, "not in the AD-3 transition table");
		}
	}

	/** Checks a transition requested through {@code drop}. */
	static void requireDrop(Stage from) {
		if (!allowed(from, DROPPED)) {
			throw new IllegalStageTransitionException(from, DROPPED, "only a non-terminal posting can be dropped");
		}
	}

}
