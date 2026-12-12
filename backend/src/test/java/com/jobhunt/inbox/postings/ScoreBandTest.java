package com.jobhunt.inbox.postings;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobhunt.profile.CandidateProfile.Thresholds;
import com.jobhunt.scoring.ScoreKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ScoreBandTest {

	/** The SPEC's thresholds: preliminary 40, full 60. */
	private static final Thresholds DEFAULT = new Thresholds(40, 60);

	@ParameterizedTest(name = "{0} {1} is {2}")
	@CsvSource({ "FULL,100,STRONG", "FULL,82,STRONG", "FULL,80,STRONG", "FULL,79,BORDERLINE", "FULL,60,BORDERLINE",
			"FULL,59,BELOW", "FULL,0,BELOW", "PRELIM,60,STRONG", "PRELIM,59,BORDERLINE", "PRELIM,45,BORDERLINE",
			"PRELIM,40,BORDERLINE", "PRELIM,39,BELOW" })
	void eachKindIsBandedAgainstItsOwnThreshold(ScoreKind kind, int score, ScoreBand band) {
		assertThat(ScoreBand.of(kind, score, false, DEFAULT)).isEqualTo(band);
	}

	@Test
	void bandsFollowTheProfileNotFixedNumbers() {
		Thresholds raised = new Thresholds(50, 70);

		assertThat(ScoreBand.of(ScoreKind.FULL, 85, false, raised)).as("70 to 89 is borderline").isEqualTo(ScoreBand.BORDERLINE);
		assertThat(ScoreBand.of(ScoreKind.FULL, 90, false, raised)).isEqualTo(ScoreBand.STRONG);
		assertThat(ScoreBand.of(ScoreKind.FULL, 69, false, raised)).isEqualTo(ScoreBand.BELOW);
		assertThat(ScoreBand.of(ScoreKind.PRELIM, 69, false, raised)).isEqualTo(ScoreBand.BORDERLINE);
		assertThat(ScoreBand.of(ScoreKind.PRELIM, 70, false, raised)).isEqualTo(ScoreBand.STRONG);
	}

	@Test
	void aDisqualifiedScoreIsBelowWhateverItsValue() {
		assertThat(ScoreBand.of(ScoreKind.FULL, 95, true, DEFAULT)).isEqualTo(ScoreBand.BELOW);
		assertThat(ScoreBand.of(ScoreKind.FULL, 65, true, DEFAULT)).isEqualTo(ScoreBand.BELOW);
		assertThat(ScoreBand.of(ScoreKind.PRELIM, 70, true, DEFAULT)).isEqualTo(ScoreBand.BELOW);
		assertThat(ScoreBand.of(ScoreKind.FULL, null, true, DEFAULT)).as("still no band without a score").isNull();
	}

	@Test
	void noScoreHasNoBand() {
		assertThat(ScoreBand.of(ScoreKind.FULL, null, false, DEFAULT)).isNull();
		assertThat(ScoreBand.of(null, null, false, DEFAULT)).isNull();
	}

}
