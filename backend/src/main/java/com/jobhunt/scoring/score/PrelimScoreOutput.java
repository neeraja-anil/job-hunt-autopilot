package com.jobhunt.scoring.score;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/** Claude's structured preliminary score of a posting with no description. */
public record PrelimScoreOutput(
		@JsonPropertyDescription("How likely the role fits the candidate, from title, company and location only, 0 to 100") int score,
		@JsonPropertyDescription("One sentence explaining the score") String summary) {
}
