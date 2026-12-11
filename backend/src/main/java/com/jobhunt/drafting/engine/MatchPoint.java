package com.jobhunt.drafting.engine;

import java.util.Objects;

/**
 * One "Why I think I'm a fit" line: a bridge sentence, then the cited fact's canonical text from the profile.
 * @param factId the profile fact it cites
 * @param text the bridge sentence, a space, then the fact's text
 */
public record MatchPoint(String factId, String text) {

	public MatchPoint {
		Objects.requireNonNull(factId, "factId");
		Objects.requireNonNull(text, "text");
	}

	/** The bridge followed by the fact, the bridge ending in a colon unless it already ends in punctuation. */
	public static MatchPoint of(String factId, String bridge, String factText) {
		String lead = bridge.strip();
		if (!lead.isEmpty() && !lead.matches(".*[:.!?;,—–-]$")) {
			lead = lead + ":";
		}
		return new MatchPoint(factId, lead.isEmpty() ? factText : lead + " " + factText);
	}

}
