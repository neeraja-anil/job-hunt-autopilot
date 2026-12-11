package com.jobhunt.scoring;

import java.util.Objects;

/** Which scoring engine is in force, for the scoring step and for run health. */
public interface ScoringEngines {

	/** The engine the next scoring step uses: {@code jobhunt.scoring.engine}, resolved against the API key. */
	Active active();

	/**
	 * @param engine the engine in force
	 * @param llmConfigured whether Claude has an API key
	 */
	record Active(ScoringEngine engine, boolean llmConfigured) {

		public Active {
			Objects.requireNonNull(engine, "engine");
		}

		public static Active of(ScoringEngineSetting setting, boolean llmConfigured) {
			return new Active(setting.resolve(llmConfigured), llmConfigured);
		}

	}

}
