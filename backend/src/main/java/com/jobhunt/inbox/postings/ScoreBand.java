package com.jobhunt.inbox.postings;

import com.jobhunt.profile.CandidateProfile.Thresholds;
import com.jobhunt.scoring.ScoreKind;

/**
 * How strong a match a score is (CAP-17), against the profile's threshold for its kind ({@code thresholds.full} for
 * a full score, {@code thresholds.prelim} for a preliminary one), so every view's badge agrees with the profile. A
 * disqualified score is {@link #BELOW} whatever its value, as the decision excludes it.
 */
public enum ScoreBand {

	/** The threshold plus {@value #STRONG_MARGIN} or more. */
	STRONG,

	/** From the threshold to the threshold plus {@value #STRONG_MARGIN} minus one. */
	BORDERLINE,

	/** Under the threshold. */
	BELOW;

	/** A score this far above its threshold, or more, is strong. */
	static final int STRONG_MARGIN = 20;

	/**
	 * The band of {@code score} of {@code kind}; {@code null} when there is no score.
	 * @param disqualified the engine found a disqualifier, so the posting is excluded whatever the score
	 */
	static ScoreBand of(ScoreKind kind, Integer score, boolean disqualified, Thresholds thresholds) {
		if (kind == null || score == null) {
			return null;
		}
		if (disqualified) {
			return BELOW;
		}
		int threshold = kind == ScoreKind.FULL ? thresholds.full() : thresholds.prelim();
		if (score >= threshold + STRONG_MARGIN) {
			return STRONG;
		}
		return score >= threshold ? BORDERLINE : BELOW;
	}

}
