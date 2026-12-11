package com.jobhunt.scoring.score;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.jobhunt.scoring.ExperienceFit;

/**
 * Claude's structured full score of a posting with a description. {@code disqualifier} is nullable in the schema
 * (an {@link Optional}).
 */
public record FullScoreOutput(
		@JsonPropertyDescription("How well the posting fits the candidate, 0 (no fit) to 100 (ideal fit)") int score,
		@JsonPropertyDescription("The hard disqualifier that applies, copied exactly from the list, or null when none applies") Optional<String> disqualifier,
		@JsonProperty("experience_fit") @JsonPropertyDescription("How the experience the posting requires compares with the candidate's band") ExperienceFit experienceFit,
		@JsonPropertyDescription("2 to 4 short points on why it fits or does not") List<String> insights,
		@JsonPropertyDescription("One sentence summing up the fit") String summary) {
}
