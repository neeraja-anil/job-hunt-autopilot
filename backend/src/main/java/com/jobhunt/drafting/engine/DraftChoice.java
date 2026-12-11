package com.jobhunt.drafting.engine;

import java.util.List;
import java.util.Objects;

import com.jobhunt.drafting.DraftEngine;

/**
 * What an engine chose for a draft's placeholders; the code fills the template with it.
 * @param matchPoints the "Why I think I'm a fit" lines, in order
 * @param firstName for {@code {first_name}}
 * @param locationLine for {@code {location_line}}
 * @param inputTokens Claude input tokens used; 0 for the free engine
 */
public record DraftChoice(DraftEngine engine, List<MatchPoint> matchPoints, String firstName, String locationLine,
		long inputTokens, long outputTokens) {

	public DraftChoice {
		Objects.requireNonNull(engine, "engine");
		matchPoints = List.copyOf(matchPoints);
		Objects.requireNonNull(firstName, "firstName");
		Objects.requireNonNull(locationLine, "locationLine");
	}

	public List<String> factIds() {
		return matchPoints.stream().map(MatchPoint::factId).toList();
	}

}
