package com.jobhunt.drafting.engine;

import java.util.Objects;

import com.jobhunt.drafting.DraftEngine;

/**
 * What an engine chose for a referral message's {@code {match_point_1}}: one bridge and the cited fact's canonical
 * text.
 * @param inputTokens Claude input tokens used; 0 for the free engine
 */
public record ReferralChoice(DraftEngine engine, MatchPoint matchPoint, long inputTokens, long outputTokens) {

	public ReferralChoice {
		Objects.requireNonNull(engine, "engine");
		Objects.requireNonNull(matchPoint, "matchPoint");
	}

}
