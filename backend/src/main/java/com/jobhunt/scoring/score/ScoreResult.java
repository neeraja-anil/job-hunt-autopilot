package com.jobhunt.scoring.score;

import java.util.List;
import java.util.Objects;

import com.jobhunt.scoring.ExperienceFit;
import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.scoring.ScoringEngine;

/**
 * A validated score from either engine, decided by {@link Decision} the same way.
 * @param disqualifier the exclusion found (Claude: an {@code exclude.semantic} rule; keyword: the matched negative
 * title term), or {@code null}
 * @param experienceFit full scores only; {@code null} for a preliminary score
 * @param insights 1 to 4 points; empty for a Claude preliminary score
 * @param model the Claude model; {@code null} for the keyword engine
 * @param inputTokens Claude tokens; 0 for the keyword engine
 */
public record ScoreResult(ScoringEngine engine, ScoreKind kind, int score, String disqualifier,
		ExperienceFit experienceFit, List<String> insights, String summary, String model, long inputTokens,
		long outputTokens) {

	public ScoreResult {
		Objects.requireNonNull(engine, "engine");
		Objects.requireNonNull(kind, "kind");
		insights = List.copyOf(insights);
		Objects.requireNonNull(summary, "summary");
		if (engine == ScoringEngine.CLAUDE) {
			Objects.requireNonNull(model, "model");
		}
	}

	public boolean disqualified() {
		return disqualifier != null;
	}

}
