package com.jobhunt.scoring;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A posting's stored score, as the morning view reads it (AD-16: dropped postings keep theirs).
 * @param kind {@code FULL} from the description, {@code PRELIM} from title, company and location only
 * @param score 0 to 100; {@code null} when a prefilter rule excluded the posting before any engine scored it
 * @param summary the engine's one-line summary; {@code null} with {@code score}
 * @param insights 1 to 4 points; empty for a Claude preliminary score or a prefilter exclusion
 * @param experienceFit full scores only; {@code null} otherwise
 * @param disqualifier the exclusion the engine found (Claude: a semantic rule; keyword: a negative title term);
 * {@code null} when none
 * @param prefilterRule the profile rule that excluded the posting; {@code null} when an engine scored it
 * @param userRestored whether the posting's current decision was the user's Restore rather than the threshold
 * @param engine the engine that scored it (for a prefilter exclusion, the engine in force at the time)
 */
public record PostingScore(UUID postingId, ScoreKind kind, Integer score, String summary, List<String> insights,
		ExperienceFit experienceFit, String disqualifier, String prefilterRule, boolean userRestored,
		ScoringEngine engine) {

	public PostingScore {
		Objects.requireNonNull(postingId, "postingId");
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(engine, "engine");
		insights = List.copyOf(insights);
	}

}
