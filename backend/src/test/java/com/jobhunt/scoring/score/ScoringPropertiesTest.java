package com.jobhunt.scoring.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobhunt.scoring.ScoringEngineSetting;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class ScoringPropertiesTest {

	private final ApplicationContextRunner context = new ApplicationContextRunner().withUserConfiguration(Bind.class);

	@ParameterizedTest
	@ValueSource(ints = { 0, -1 })
	void rejectsACapBelowOne(int cap) {
		assertThatThrownBy(() -> new ScoringProperties(cap, ScoringEngineSetting.AUTO)).hasMessageContaining("must be at least 1");
		context.withPropertyValues("jobhunt.scoring.max-llm-calls-per-run=" + cap)
			.run(started -> assertThat(started).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("jobhunt.scoring.max-llm-calls-per-run must be at least 1"));
	}

	@Test
	void defaultsTo300CallsAndTheAutoEngine() {
		context.run(started -> {
			assertThat(started.getBean(ScoringProperties.class).maxLlmCallsPerRun()).isEqualTo(300);
			assertThat(started.getBean(ScoringProperties.class).engine()).isEqualTo(ScoringEngineSetting.AUTO);
		});
	}

	@ParameterizedTest
	@ValueSource(strings = { "keyword", "KEYWORD", "claude", "auto" })
	void bindsTheEngineIgnoringCase(String engine) {
		context.withPropertyValues("jobhunt.scoring.engine=" + engine)
			.run(started -> assertThat(started.getBean(ScoringProperties.class).engine())
				.isEqualTo(ScoringEngineSetting.valueOf(engine.toUpperCase(java.util.Locale.ROOT))));
	}

	@Test
	void aBlankEngineMeansAuto() {
		context.withPropertyValues("jobhunt.scoring.engine=")
			.run(started -> assertThat(started.getBean(ScoringProperties.class).engine())
				.isEqualTo(ScoringEngineSetting.AUTO));
		assertThat(new ScoringProperties(300, null).engine()).isEqualTo(ScoringEngineSetting.AUTO);
	}

	@Test
	void rejectsAnUnknownEngine() {
		context.withPropertyValues("jobhunt.scoring.engine=gpt")
			.run(started -> assertThat(started).hasFailed());
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties(ScoringProperties.class)
	static class Bind {

	}

}
