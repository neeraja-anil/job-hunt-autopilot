package com.jobhunt.scoring.score;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.platform.llm.LlmPort;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.scoring.ExperienceFit;
import com.jobhunt.sourcing.PostingForScoring;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.sourcing.WorkMode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * {@code scoring/golden-set.yaml}, and one posting's evaluation through the same prefilter, scorer (Claude or the
 * keyword engine) and decision the scoring step uses.
 */
final class GoldenSet {

	private static final YAMLMapper YAML = YAMLMapper.builder()
		.propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
		.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
		.build();

	private GoldenSet() {
	}

	static List<GoldenPosting> load() {
		try (InputStream in = GoldenSet.class.getResourceAsStream("/scoring/golden-set.yaml")) {
			Objects.requireNonNull(in, "scoring/golden-set.yaml");
			return YAML.readValue(in, File.class).postings();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** Prefilter, then (when kept) one Claude call, then the decision. */
	static Outcome evaluate(GoldenPosting golden, CandidateProfile profile, LlmPort llm, String model) {
		return evaluate(golden, profile, new ClaudeScorer(llm, profile, model), golden.expect());
	}

	/** Prefilter, then (when kept) the keyword engine, then the decision; judged against {@code expect_keyword}. */
	static Outcome evaluateKeyword(GoldenPosting golden, CandidateProfile profile) {
		return evaluate(golden, profile, new KeywordScorer(profile), golden.expectedKeyword());
	}

	private static Outcome evaluate(GoldenPosting golden, CandidateProfile profile, Scorer scorer, String expected) {
		PostingForScoring posting = golden.posting();
		Optional<String> rule = Prefilter.exclusion(posting, profile);
		if (rule.isPresent()) {
			return new Outcome(golden, expected, Decision.excluded(), rule.get(), null);
		}
		ScoreResult score = scorer.score(posting);
		return new Outcome(golden, expected,
				Decision.of(score.kind(), score.score(), score.disqualified(), profile.thresholds()), null, score);
	}

	record File(List<GoldenPosting> postings) {
	}

	/**
	 * @param fake Claude's output for the fake LlmPort; absent when the prefilter must drop the posting
	 * @param expectKeyword the keyword engine's expected outcome when it differs from Claude's {@code expect}
	 */
	record GoldenPosting(String id, String source, String title, String company, String location, WorkMode workMode,
			List<String> restrictions, String description, String salaryText, Fake fake, String expect,
			String expectKeyword) {

		/** What the keyword engine is expected to decide. */
		String expectedKeyword() {
			return expectKeyword != null ? expectKeyword : expect;
		}

		PostingForScoring posting() {
			return new PostingForScoring(UUID.nameUUIDFromBytes(id.getBytes()), title, company, location, workMode,
					restrictions == null ? List.of() : restrictions, description, salaryText, 0, null);
		}

		/** What the fake LlmPort returns as Claude's output. */
		Object fakeOutput() {
			Objects.requireNonNull(fake, id + " has no fake output");
			if (description == null) {
				return new PrelimScoreOutput(fake.score(), "Golden preliminary score.");
			}
			return new FullScoreOutput(fake.score(), Optional.ofNullable(fake.disqualifier()), ExperienceFit.WITHIN,
					List.of("Golden insight one", "Golden insight two"), "Golden full score.");
		}

	}

	record Fake(int score, String disqualifier) {
	}

	/**
	 * @param expected the outcome the engine is expected to reach
	 * @param rule the prefilter rule that dropped it, or {@code null}
	 * @param score the engine's score, or {@code null}
	 */
	record Outcome(GoldenPosting golden, String expected, Decision decision, String rule, ScoreResult score) {

		String actual() {
			return decision.stage() == Stage.DROPPED ? "DROPPED(" + decision.dropReason() + ")" : decision.stage().name();
		}

		String line() {
			String how = rule != null ? "prefilter " + rule
					: score.kind() + " " + score.score() + (score.disqualified() ? " disqualifier: " + score.disqualifier()
							: "") + (score.experienceFit() == null ? "" : " experience " + score.experienceFit())
							+ " - " + score.summary();
			return "%-28s expect %-24s got %-24s %s".formatted(golden.id(), expected, actual(), how);
		}

	}

}
