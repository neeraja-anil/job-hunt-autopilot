package com.jobhunt.drafting.engine;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/**
 * Claude's structured answer for a draft (AD-11): only fact ids, bridge sentences, the first name and the location
 * line. The code inserts each fact's canonical text and fills the trusted template; Claude writes no other wording.
 */
public record DraftOutput(
		@JsonProperty("match_points") @JsonPropertyDescription("Exactly two match points, each citing a different fact") List<MatchPointOutput> matchPoints,
		@JsonProperty("first_name") @JsonPropertyDescription("The contact's first name, copied from their recorded name, or \"Hiring Team\" when no name is given") String firstName,
		@JsonProperty("location_line") @JsonPropertyDescription("One of the allowed location lines, copied exactly") String locationLine) {

	/**
	 * One match point: which requirement of the posting it answers, and the sentence that leads into the fact.
	 */
	public record MatchPointOutput(
			@JsonProperty("fact_id") @JsonPropertyDescription("The id of the candidate fact this point cites, copied exactly") String factId,
			@JsonProperty("requirement_text") @JsonPropertyDescription("The posting's requirement this point answers, quoted briefly") String requirementText,
			@JsonProperty("bridge_sentence") @JsonPropertyDescription("A short lead-in that names the requirement and ends with a colon; no numbers or skills that the cited fact does not contain") String bridgeSentence) {
	}

}
