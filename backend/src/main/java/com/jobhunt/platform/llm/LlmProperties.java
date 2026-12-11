package com.jobhunt.platform.llm;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code jobhunt.llm}: the API key and, per {@link LlmUse}, the model, effort and output-token limit (AD-10).
 * @param apiKey from {@code ANTHROPIC_API_KEY}; blank means Claude is not configured
 * @param uses one entry per use; every use must be present
 */
@ConfigurationProperties("jobhunt.llm")
public record LlmProperties(String apiKey, Map<LlmUse, UseConfig> uses) {

	/** The effort levels the API accepts. */
	static final Set<String> EFFORTS = Set.of("low", "medium", "high", "xhigh", "max");

	public LlmProperties {
		apiKey = apiKey == null ? "" : apiKey.strip();
		Map<LlmUse, UseConfig> copy = new EnumMap<>(LlmUse.class);
		if (uses != null) {
			copy.putAll(uses);
		}
		for (LlmUse use : LlmUse.values()) {
			if (!copy.containsKey(use)) {
				throw new IllegalArgumentException("jobhunt.llm.uses." + use.name().toLowerCase(Locale.ROOT)
						+ " is not configured (model, effort, max-tokens)");
			}
		}
		uses = Map.copyOf(copy);
	}

	public boolean configured() {
		return !apiKey.isEmpty();
	}

	public UseConfig use(LlmUse use) {
		return uses.get(use);
	}

	/**
	 * @param model the Claude model id, e.g. {@code claude-haiku-5-5}
	 * @param effort {@code low}, {@code medium}, {@code high}, {@code xhigh} or {@code max}
	 * @param maxTokens the output-token limit of one call
	 * @param refusalFallback opt the use's requests into the API's server-side refusal fallbacks
	 * ({@code fallbacks: "default"}, on the beta Messages API); only for models that have them (Opus 5.5, not Haiku)
	 */
	public record UseConfig(String model, String effort, int maxTokens, @DefaultValue("false") boolean refusalFallback) {

		public UseConfig {
			if (model == null || model.isBlank()) {
				throw new IllegalArgumentException("model must not be blank");
			}
			Objects.requireNonNull(effort, "effort");
			effort = effort.strip().toLowerCase(Locale.ROOT);
			if (!EFFORTS.contains(effort)) {
				throw new IllegalArgumentException("effort must be one of " + EFFORTS + ": " + effort);
			}
			if (maxTokens <= 0) {
				throw new IllegalArgumentException("max-tokens must be positive: " + maxTokens);
			}
		}

	}

}
