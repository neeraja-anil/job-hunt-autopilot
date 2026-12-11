package com.jobhunt.scoring.score;

import com.jobhunt.platform.llm.LlmPort;
import com.jobhunt.scoring.ScoringEngines;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

/** {@link ScoringEngines} from {@code jobhunt.scoring.engine} and whether {@link LlmPort} has a key, read each time. */
@Service
@EnableConfigurationProperties(ScoringProperties.class)
class ScoringEngineService implements ScoringEngines {

	private final ScoringProperties properties;

	private final LlmPort llm;

	ScoringEngineService(ScoringProperties properties, LlmPort llm) {
		this.properties = properties;
		this.llm = llm;
	}

	@Override
	public Active active() {
		return Active.of(properties.engine(), llm.configured());
	}

}
