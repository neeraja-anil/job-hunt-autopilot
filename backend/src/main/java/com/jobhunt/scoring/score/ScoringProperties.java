package com.jobhunt.scoring.score;

import java.util.Objects;

import com.jobhunt.scoring.ScoringEngineSetting;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code jobhunt.scoring}.
 * @param maxLlmCallsPerRun the per-Run Claude call cap (AD-10); the keyword engine makes no calls and is not capped
 * @param engine {@code auto} (Claude with an API key, otherwise keyword), {@code keyword} or {@code claude}; blank
 * (as a blank environment variable leaves it) means {@code auto}
 */
@ConfigurationProperties("jobhunt.scoring")
record ScoringProperties(@DefaultValue("300") int maxLlmCallsPerRun,
		@DefaultValue("auto") ScoringEngineSetting engine) {

	ScoringProperties {
		if (maxLlmCallsPerRun < 1) {
			throw new IllegalArgumentException(
					"jobhunt.scoring.max-llm-calls-per-run must be at least 1: " + maxLlmCallsPerRun);
		}
		engine = Objects.requireNonNullElse(engine, ScoringEngineSetting.AUTO);
	}

}
