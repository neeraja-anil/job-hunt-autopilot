package com.jobhunt.scoring.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.jobhunt.platform.llm.FakeLlmPort;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.internal.TestProfiles;
import com.jobhunt.scoring.score.GoldenSet.GoldenPosting;
import com.jobhunt.scoring.score.GoldenSet.Outcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The golden set in CI: prefilter and decision logic, with a fake LlmPort returning each posting's {@code fake}
 * output, and the real keyword engine (deterministic, no network) against {@code expect_keyword}, or {@code expect}
 * when the posting has none. The same set runs against real Claude only in {@link GoldenSetEvalTest}, by hand.
 */
class GoldenSetTest {

	private static final CandidateProfile PROFILE = TestProfiles.load();

	static List<GoldenPosting> postings() {
		return GoldenSet.load();
	}

	@Test
	void coversEveryKindOfOutcome() {
		assertThat(postings()).hasSizeGreaterThanOrEqualTo(20)
			.extracting(GoldenPosting::expect)
			.contains("SCORED", "PRELIM_SCORED", "DROPPED(EXCLUDED)", "DROPPED(BELOW_THRESHOLD)");
		assertThat(postings()).extracting(GoldenPosting::id).doesNotHaveDuplicates();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("postings")
	void decidesAsExpected(GoldenPosting golden) {
		FakeLlmPort llm = new FakeLlmPort();
		if (golden.fake() != null) {
			llm.enqueue(LlmUse.SCORING, golden.fakeOutput());
		}

		Outcome outcome = GoldenSet.evaluate(golden, PROFILE, llm, "fake");

		assertThat(outcome.actual()).as(outcome.line()).isEqualTo(golden.expect());
		if (golden.fake() == null) {
			assertThat(outcome.rule()).as("dropped by the prefilter").isNotNull();
			assertThat(llm.requests()).as("no Claude call for a prefilter drop").isEmpty();
		}
		else {
			assertThat(outcome.rule()).as("kept by the prefilter: " + outcome.rule()).isNull();
			assertThat(llm.requests()).hasSize(1);
		}
	}

	@ParameterizedTest(name = "keyword: {0}")
	@MethodSource("postings")
	void theKeywordEngineDecidesAsExpected(GoldenPosting golden) {
		Outcome outcome = GoldenSet.evaluateKeyword(golden, PROFILE);
		System.out.println("Golden set, keyword engine: " + outcome.line());

		assertThat(outcome.actual()).as(outcome.line()).isEqualTo(golden.expectedKeyword());
		if (outcome.score() != null) {
			assertThat(outcome.score().model()).isNull();
			assertThat(outcome.score().inputTokens()).isZero();
		}
	}

}
