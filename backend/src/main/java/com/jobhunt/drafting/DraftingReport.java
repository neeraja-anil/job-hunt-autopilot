package com.jobhunt.drafting;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What one drafting step did.
 * @param attempts postings attempted (drafted or failed)
 * @param failed of {@code attempts}, those that failed
 * @param skippedNoKey postings left {@code CONTACTS_READY} because Claude turned out to have no API key
 * @param leftByCap postings left {@code CONTACTS_READY} because the Run's Claude call cap was reached
 * @param cap the per-Run Claude call cap in force
 * @param llmCalls Claude calls made by this step
 * @param engine the engine the step drafted with
 */
public record DraftingReport(int attempts, int failed, int skippedNoKey, int leftByCap, int cap, int llmCalls,
		long inputTokens, long outputTokens, DraftEngine engine) {

	/** The Run error naming a missing key, exactly as scoring's. */
	public static final String NO_KEY = "ANTHROPIC_API_KEY is not set";

	public DraftingReport {
		Objects.requireNonNull(engine, "engine");
	}

	/** Whether every posting that needed a draft was attempted and nothing failed. */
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
			problems.add("LLM call cap of " + cap + " reached; " + leftByCap + " posting(s) left CONTACTS_READY");
		}
		if (failed > 0) {
			problems.add("Drafting failed for " + failed + " posting(s)");
		}
		return problems;
	}

}
