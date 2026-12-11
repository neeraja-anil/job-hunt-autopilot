package com.jobhunt.inbox.runhealth;

import com.jobhunt.scoring.ScoringEngine;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The scoring engine the next Run uses, from {@code jobhunt.scoring.engine} and the API key.
 * @param engine {@code CLAUDE}, or {@code KEYWORD} for the free keyword scorer
 * @param llmConfigured whether an Anthropic API key is set
 */
public record RunHealthScoring(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ScoringEngine engine,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Whether an Anthropic API key is set") boolean llmConfigured) {
}
