package com.jobhunt.scoring.score;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobhunt.profile.CandidateProfile.Thresholds;
import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.Stage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DecisionTest {

	private static final Thresholds THRESHOLDS = new Thresholds(40, 60);

	@ParameterizedTest
	@CsvSource(nullValues = "null", value = { "FULL, 78, false, SCORED, null", "FULL, 60, false, SCORED, null",
			"FULL, 59, false, DROPPED, BELOW_THRESHOLD", "FULL, 12, false, DROPPED, BELOW_THRESHOLD",
			"FULL, 65, true, DROPPED, EXCLUDED", "FULL, 100, true, DROPPED, EXCLUDED",
			"PRELIM, 55, false, PRELIM_SCORED, null", "PRELIM, 40, false, PRELIM_SCORED, null",
			"PRELIM, 39, false, DROPPED, BELOW_THRESHOLD", "PRELIM, 0, false, DROPPED, BELOW_THRESHOLD" })
	void decidesAgainstTheKindsThreshold(ScoreKind kind, int score, boolean disqualified, Stage stage,
			DropReason reason) {
		Decision decision = Decision.of(kind, score, disqualified, THRESHOLDS);

		assertThat(decision).isEqualTo(new Decision(stage, reason));
		assertThat(decision.qualified()).isEqualTo(stage != Stage.DROPPED);
	}

	@ParameterizedTest
	@CsvSource({ "FULL, SCORED", "PRELIM, PRELIM_SCORED" })
	void aRestoreQualifiesByKindWithNoThreshold(ScoreKind kind, Stage stage) {
		Decision decision = Decision.restored(kind);

		assertThat(decision).isEqualTo(new Decision(stage, null));
		assertThat(decision.qualified()).isTrue();
	}

}
