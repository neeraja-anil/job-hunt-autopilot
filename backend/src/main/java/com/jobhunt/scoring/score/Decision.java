package com.jobhunt.scoring.score;

import java.util.Objects;

import com.jobhunt.profile.CandidateProfile.Thresholds;
import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.Stage;

/**
 * The qualify-or-drop decision (AD-16), made only here.
 * @param stage {@code SCORED}, {@code PRELIM_SCORED} or {@code DROPPED}
 * @param dropReason why it was dropped; {@code null} unless {@code DROPPED}
 */
public record Decision(Stage stage, DropReason dropReason) {

	public Decision {
		Objects.requireNonNull(stage, "stage");
		if ((stage == Stage.DROPPED) != (dropReason != null)) {
			throw new IllegalArgumentException("a drop reason goes with DROPPED only");
		}
	}

	/** A prefilter rule matched. */
	public static Decision excluded() {
		return new Decision(Stage.DROPPED, DropReason.EXCLUDED);
	}

	/**
	 * A Claude score's decision: a disqualifier means {@code DROPPED(EXCLUDED)} whatever the score; otherwise a full
	 * score at or above {@code thresholds.full} is {@code SCORED}, a preliminary one at or above
	 * {@code thresholds.prelim} is {@code PRELIM_SCORED}, and anything lower is {@code DROPPED(BELOW_THRESHOLD)}.
	 */
	public static Decision of(ScoreKind kind, int score, boolean disqualified, Thresholds thresholds) {
		if (disqualified) {
			return excluded();
		}
		int threshold = kind == ScoreKind.FULL ? thresholds.full() : thresholds.prelim();
		if (score >= threshold) {
			return new Decision(kind == ScoreKind.FULL ? Stage.SCORED : Stage.PRELIM_SCORED, null);
		}
		return new Decision(Stage.DROPPED, DropReason.BELOW_THRESHOLD);
	}

	/**
	 * A restored posting's decision: the user's Restore qualifies it whatever the score, the threshold or a
	 * disqualifier, by its kind: {@code FULL} is {@code SCORED}, {@code PRELIM} is {@code PRELIM_SCORED}.
	 */
	public static Decision restored(ScoreKind kind) {
		return new Decision(kind == ScoreKind.FULL ? Stage.SCORED : Stage.PRELIM_SCORED, null);
	}

	public boolean qualified() {
		return stage != Stage.DROPPED;
	}

}
