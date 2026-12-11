package com.jobhunt.scoring;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** {@code jobhunt.scoring.engine} resolved against whether an API key is set (story 6b, engine selection). */
class ScoringEngineSettingTest {

	@ParameterizedTest(name = "{0}, key set {1}: {2}")
	@CsvSource({ "AUTO, true, CLAUDE", "AUTO, false, KEYWORD", "KEYWORD, true, KEYWORD", "KEYWORD, false, KEYWORD",
			"CLAUDE, true, CLAUDE", "CLAUDE, false, CLAUDE" })
	void resolves(ScoringEngineSetting setting, boolean llmConfigured, ScoringEngine expected) {
		assertThat(setting.resolve(llmConfigured)).isEqualTo(expected);
		assertThat(ScoringEngines.Active.of(setting, llmConfigured))
			.isEqualTo(new ScoringEngines.Active(expected, llmConfigured));
	}

}
