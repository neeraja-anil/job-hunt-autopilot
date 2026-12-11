package com.jobhunt.scoring.score;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmPort;
import com.jobhunt.platform.llm.LlmRequest;
import com.jobhunt.platform.llm.LlmResponse;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.scoring.ScoringEngine;
import com.jobhunt.sourcing.PostingForScoring;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Asks Claude for a posting's score through {@link LlmPort} ({@link LlmUse#SCORING}) and validates the structured
 * output: a full score when the posting has a description, otherwise a preliminary one from title, company and
 * location only. A disqualifier counts only when it names one of the profile's {@code exclude.semantic} rules; anything
 * else Claude puts there is ignored, and the score decides.
 */
public final class ClaudeScorer implements Scorer {

	static final int MAX_INSIGHTS = 4;

	private static final Logger log = LoggerFactory.getLogger(ClaudeScorer.class);

	private final LlmPort llm;

	private final List<String> semanticRules;

	private final String model;

	private final String fullSystem;

	private final String prelimSystem;

	/** @param model the configured scoring model, recorded on the score */
	public ClaudeScorer(LlmPort llm, CandidateProfile profile, String model) {
		this.llm = Objects.requireNonNull(llm, "llm");
		this.semanticRules = profile.exclude().semantic();
		this.model = Objects.requireNonNull(model, "model");
		this.fullSystem = ScoringPrompts.fullSystem(profile);
		this.prelimSystem = ScoringPrompts.prelimSystem(profile);
	}

	/**
	 * Makes one Claude call.
	 * @throws LlmException if the call fails, is refused, or returns invalid output (with the tokens it used)
	 */
	@Override
	public ScoreResult score(PostingForScoring posting) {
		return posting.hasDescription() ? full(posting) : prelim(posting);
	}

	private ScoreResult full(PostingForScoring posting) {
		LlmResponse<FullScoreOutput> response = llm.complete(new LlmRequest<>(LlmUse.SCORING, fullSystem,
				ScoringPrompts.fullPrompt(posting), FullScoreOutput.class));
		FullScoreOutput output = response.output();
		if (output == null) {
			throw invalid("no output", response);
		}
		requireScore(output.score(), response);
		String summary = requireSummary(output.summary(), response);
		if (output.experienceFit() == null) {
			throw invalid("no experience_fit", response);
		}
		List<String> insights = output.insights() == null ? List.of()
				: output.insights().stream().filter(Objects::nonNull).map(String::strip).filter(s -> !s.isEmpty())
					.limit(MAX_INSIGHTS).toList();
		if (insights.isEmpty()) {
			throw invalid("no insights", response);
		}
		String disqualifier = output.disqualifier() == null ? null
				: output.disqualifier().flatMap(value -> semanticRule(posting, value)).orElse(null);
		return new ScoreResult(ScoringEngine.CLAUDE, ScoreKind.FULL, output.score(), disqualifier,
				output.experienceFit(), insights, summary, model, response.inputTokens(), response.outputTokens());
	}

	private ScoreResult prelim(PostingForScoring posting) {
		LlmResponse<PrelimScoreOutput> response = llm.complete(new LlmRequest<>(LlmUse.SCORING, prelimSystem,
				ScoringPrompts.prelimPrompt(posting), PrelimScoreOutput.class));
		PrelimScoreOutput output = response.output();
		if (output == null) {
			throw invalid("no output", response);
		}
		requireScore(output.score(), response);
		return new ScoreResult(ScoringEngine.CLAUDE, ScoreKind.PRELIM, output.score(), null, null, List.of(),
				requireSummary(output.summary(), response), model, response.inputTokens(), response.outputTokens());
	}

	/**
	 * The profile rule a disqualifier names: equal to it, ignoring case, spacing and punctuation, or one of the two
	 * starting with the other on a word boundary (Claude quoting the rule's leading words, or adding a reason after
	 * it). Empty, with a warning for anything but a blank value, when it names no rule.
	 */
	Optional<String> semanticRule(PostingForScoring posting, String disqualifier) {
		String said = Prefilter.words(disqualifier);
		if (said.isEmpty()) {
			return Optional.empty();
		}
		Optional<String> rule = semanticRules.stream().filter(candidate -> {
			String wanted = Prefilter.words(candidate);
			return !wanted.isEmpty() && (said.equals(wanted) || wanted.startsWith(said + " ")
					|| said.startsWith(wanted + " "));
		}).findFirst();
		if (rule.isEmpty()) {
			log.warn("Posting {}: ignoring a disqualifier that names no exclude.semantic rule: {}", posting.id(),
					disqualifier.strip());
		}
		return rule;
	}

	private static void requireScore(int score, LlmResponse<?> response) {
		if (score < 0 || score > 100) {
			throw invalid("score " + score + " is outside 0-100", response);
		}
	}

	private static String requireSummary(String summary, LlmResponse<?> response) {
		if (summary == null || summary.isBlank()) {
			throw invalid("no summary", response);
		}
		return summary.strip();
	}

	private static LlmException invalid(String problem, LlmResponse<?> response) {
		return new LlmException("Claude returned invalid output: " + problem, response.inputTokens(),
				response.outputTokens(), null);
	}

}
