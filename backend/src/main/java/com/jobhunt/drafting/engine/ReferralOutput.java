package com.jobhunt.drafting.engine;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.jobhunt.drafting.engine.DraftOutput.MatchPointOutput;

/**
 * Claude's structured answer for a referral message (AD-11): one match point only, a fact id and the bridge into it.
 * The code inserts the fact's canonical text and fills the trusted template; Claude writes no other wording, and never
 * sees the person's name.
 */
public record ReferralOutput(
		@JsonProperty("match_point") @JsonPropertyDescription("The one match point, citing the fact that best answers the posting") MatchPointOutput matchPoint) {
}
