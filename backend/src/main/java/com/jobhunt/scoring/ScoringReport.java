package com.jobhunt.scoring;

import java.util.ArrayList;
import java.util.List;

/**
 * What one scoring step did.
 * @param attempts postings attempted (decided or failed)
 * @param failed of {@code attempts}, those that failed
 * @param skippedNoKey postings the prefilter kept that stayed {@code NEW} because the Claude engine has no API key
 * @param leftByCap postings the prefilter kept that stayed {@code NEW} because the per-Run Claude call cap was
 * reached; 0 when it was not
 * @param cap the per-Run Claude call cap in force
 * @param llmCalls Claude calls made
 * @param engine the engine the step scored with
 */
public record ScoringReport(int attempts, int failed, int skippedNoKey, int leftByCap, int cap, int llmCalls,
		long inputTokens, long outputTokens, ScoringEngine engine) {

	public ScoringReport {
		java.util.Objects.requireNonNull(engine, "engine");
	}

	/** The Run error naming a missing key, exactly. */
	public static final String NO_KEY = "ANTHROPIC_API_KEY is not set";

	/** Whether everything that needed scoring was attempted and nothing failed. */
	public boolean complete() {
		return failed == 0 && skippedNoKey == 0 && leftByCap == 0;
	}

	/** Why the step was not complete, one phrase per reason; empty when {@link #complete()}. */
	public List<String> problems() {
		List<String> problems = new ArrayList<>();
		if (skippedNoKey > 0) {
			problems.add(NO_KEY);
		}
		if (leftByCap > 0) {
			problems.add("LLM call cap of " + cap + " reached; " + leftByCap + " posting(s) left NEW");
		}
		if (failed > 0) {
			problems.add("Scoring failed for " + failed + " posting(s)");
		}
		return problems;
	}

}
