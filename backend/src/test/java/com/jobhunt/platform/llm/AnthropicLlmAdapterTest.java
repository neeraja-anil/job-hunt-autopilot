package com.jobhunt.platform.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.Map;

import com.anthropic.core.ObjectMappers;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredMessage;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.jobhunt.scoring.ExperienceFit;
import com.jobhunt.scoring.score.FullScoreOutput;
import com.jobhunt.scoring.score.PrelimScoreOutput;
import org.junit.jupiter.api.Test;

/** The adapter's request shape, response mapping and no-key behavior, without any network call. */
class AnthropicLlmAdapterTest {

	static final LlmProperties.UseConfig HAIKU = new LlmProperties.UseConfig("claude-haiku-5-5", "low", 2048, false);

	/** The SDK's own mapper, so a test response is read exactly as a real one is. */
	private static final JsonMapper SDK_JSON = ObjectMappers.jsonMapper();

	static final LlmProperties.UseConfig OPUS = new LlmProperties.UseConfig("claude-opus-5-5", "medium", 4096, true);

	static LlmProperties properties(String key) {
		return new LlmProperties(key, Map.of(LlmUse.SCORING, HAIKU, LlmUse.DRAFTING, OPUS, LlmUse.EXTRACTION, OPUS));
	}

	@Test
	void buildsAStructuredOutputRequestWithTheUsesModelEffortAndLimit() {
		String body = AnthropicLlmAdapter.params(HAIKU,
				new LlmRequest<>(LlmUse.SCORING, "the system", "the prompt", FullScoreOutput.class))
			.rawParams()
			._body()
			.toString();

		assertThat(body).contains("model=claude-haiku-5-5", "maxTokens=2048", "effort=low", "type=json_schema",
				"system=System{string=the system}", "string=the prompt");
		assertThat(body).contains("disqualifier={type=[string, null]", "experience_fit={type=string, enum=[BELOW,"
				+ " WITHIN, ABOVE, NOT_STATED]", "required=[disqualifier, experience_fit, insights, score, summary]");
		assertThat(body).as("no thinking, sampling or tools").contains("thinking=,", "tools=,").doesNotContain("temperature");
	}

	@Test
	void anOpusRequestOptsIntoServerSideRefusalFallbacksOnTheBetaApi() {
		var params = AnthropicLlmAdapter.betaParams(OPUS,
				new LlmRequest<>(LlmUse.DRAFTING, "the system", "the prompt", PrelimScoreOutput.class))
			.rawParams();

		assertThat(AnthropicLlmAdapter.refusalFallback(OPUS)).isTrue();
		assertThat(AnthropicLlmAdapter.refusalFallback(HAIKU)).as("off for this use").isFalse();
		assertThat(params.betas().orElseThrow()).extracting(Object::toString)
			.contains("server-side-fallback-2026-07-01");
		assertThat(params._body().toString()).contains("model=claude-opus-5-5", "maxTokens=4096", "effort=medium",
				"type=json_schema", "fallbacks=BetaFallbacksParam{default_=default}", "string=the prompt");
	}

	@Test
	void aBetaResponseIsReadAfterItsLastFallbackBlock() {
		LlmResponse<PrelimScoreOutput> response = AnthropicLlmAdapter.toResponse(betaMessage("end_turn",
				"[{\"type\": \"text\", \"text\": \"{\\\"score\\\": 1, \\\"summary\\\": \\\"first\\\"}\", \"citations\": null},"
						+ " {\"type\": \"fallback\", \"from\": {\"model\": \"claude-opus-5-5\"},"
						+ " \"to\": {\"model\": \"claude-opus-5\"}, \"trigger\": {\"type\": \"refusal\"}},"
						+ " {\"type\": \"text\", \"text\": \"{\\\"score\\\": 60, \\\"summary\\\": \\\"Likely.\\\"}\", \"citations\": null}]"),
				PrelimScoreOutput.class);

		assertThat(response).isEqualTo(new LlmResponse<>(new PrelimScoreOutput(60, "Likely."), 1200, 80));
	}

	@Test
	void aBetaRefusalThatStandsIsAnLlmExceptionWithItsTokens() {
		assertThatThrownBy(() -> AnthropicLlmAdapter.toResponse(betaMessage("refusal", "[]"), PrelimScoreOutput.class))
			.isInstanceOf(LlmException.class)
			.hasMessageContaining("Claude refused the request")
			.satisfies(ex -> assertThat(((LlmException) ex).inputTokens()).isEqualTo(1200));
	}

	private static com.anthropic.models.beta.messages.StructuredMessage<PrelimScoreOutput> betaMessage(String stop,
			String content) {
		try {
			String json = """
					{"id": "msg_test", "type": "message", "role": "assistant", "model": "claude-opus-5-5",
					 "content": %s, "stop_reason": "%s", "stop_sequence": null,
					 "usage": {"input_tokens": 1200, "output_tokens": 80}}""".formatted(content, stop);
			return new com.anthropic.models.beta.messages.StructuredMessage<>(PrelimScoreOutput.class,
					SDK_JSON.readValue(json, com.anthropic.models.beta.messages.BetaMessage.class));
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@Test
	void buildsThePreliminaryScoreSchema() {
		String body = AnthropicLlmAdapter.params(HAIKU,
				new LlmRequest<>(LlmUse.SCORING, "s", "p", PrelimScoreOutput.class))
			.rawParams()
			._body()
			.toString();

		assertThat(body).contains("required=[score, summary]");
	}

	@Test
	void withoutAKeyIsNotConfiguredAndNeverCalls() {
		AnthropicLlmAdapter adapter = new AnthropicLlmAdapter(properties("  "));

		assertThat(adapter.configured()).isFalse();
		assertThatThrownBy(() -> adapter.complete(new LlmRequest<>(LlmUse.SCORING, "s", "p", PrelimScoreOutput.class)))
			.isInstanceOf(LlmNotConfiguredException.class)
			.hasMessage("ANTHROPIC_API_KEY is not set");
		adapter.destroy();
	}

	@Test
	void withAKeyIsConfigured() {
		AnthropicLlmAdapter adapter = new AnthropicLlmAdapter(properties("sk-test"));
		try {
			assertThat(adapter.configured()).isTrue();
		}
		finally {
			adapter.destroy();
		}
	}

	@Test
	void rejectsAnUnknownEffortOrAMissingUse() {
		assertThatThrownBy(() -> new LlmProperties.UseConfig("claude-haiku-5-5", "extreme", 10, false))
			.hasMessageContaining("effort must be one of");
		assertThatThrownBy(() -> new LlmProperties("", Map.of(LlmUse.SCORING, HAIKU)))
			.hasMessageContaining("jobhunt.llm.uses.drafting is not configured");
	}

	@Test
	void mapsAStructuredResponseWithItsTokens() {
		LlmResponse<PrelimScoreOutput> response = AnthropicLlmAdapter.toResponse(
				message(StopReason.END_TURN, "{\"score\": 55, \"summary\": \"Likely.\"}"), PrelimScoreOutput.class);

		assertThat(response).isEqualTo(new LlmResponse<>(new PrelimScoreOutput(55, "Likely."), 1200, 80));
	}

	@Test
	void mapsANullableDisqualifier() {
		FullScoreOutput output = AnthropicLlmAdapter.toResponse(message(FullScoreOutput.class, StopReason.END_TURN,
				"{\"score\": 70, \"disqualifier\": null, \"experience_fit\": \"WITHIN\", \"insights\": [\"a\"],"
						+ " \"summary\": \"s\"}"), FullScoreOutput.class)
			.output();

		assertThat(output.disqualifier()).isEmpty();
		assertThat(output.experienceFit()).isEqualTo(ExperienceFit.WITHIN);
	}

	@Test
	void aRefusalIsAnLlmExceptionWithItsTokens() {
		assertFailsWithTokens(message(StopReason.REFUSAL, "{}"), "Claude refused the request");
	}

	@Test
	void outputCutOffAtMaxTokensIsAnLlmExceptionWithItsTokens() {
		assertFailsWithTokens(message(StopReason.MAX_TOKENS, "{\"score\": 5"), "cut off at max-tokens");
	}

	@Test
	void noStructuredContentIsAnLlmExceptionWithItsTokens() {
		assertFailsWithTokens(message(StopReason.END_TURN, null), "no structured output");
	}

	@Test
	void outputThatDoesNotDeserializeIsAnLlmExceptionWithItsTokens() {
		assertFailsWithTokens(message(StopReason.END_TURN, "not json at all"), "did not fit PrelimScoreOutput");
		assertFailsWithTokens(message(StopReason.END_TURN, "{\"score\": \"high\", \"summary\": \"s\"}"),
				"did not fit PrelimScoreOutput");
	}

	private static void assertFailsWithTokens(StructuredMessage<PrelimScoreOutput> message, String error) {
		assertThatThrownBy(() -> AnthropicLlmAdapter.toResponse(message, PrelimScoreOutput.class))
			.isInstanceOf(LlmException.class)
			.hasMessageContaining(error)
			.satisfies(ex -> {
				assertThat(((LlmException) ex).inputTokens()).isEqualTo(1200);
				assertThat(((LlmException) ex).outputTokens()).isEqualTo(80);
			});
	}

	/** A Messages response with 1200 input and 80 output tokens and one text block, or none when {@code text} is null. */
	private static StructuredMessage<PrelimScoreOutput> message(StopReason stop, String text) {
		return message(PrelimScoreOutput.class, stop, text);
	}

	private static <T> StructuredMessage<T> message(Class<T> type, StopReason stop, String text) {
		try {
			String content = text == null ? "[]"
					: "[{\"type\": \"text\", \"text\": " + SDK_JSON.writeValueAsString(text) + ", \"citations\": null}]";
			String json = """
					{"id": "msg_test", "type": "message", "role": "assistant", "model": "claude-haiku-5-5",
					 "content": %s, "stop_reason": "%s", "stop_sequence": null,
					 "usage": {"input_tokens": 1200, "output_tokens": 80}}""".formatted(content, stop.asString());
			return new StructuredMessage<>(type, SDK_JSON.readValue(json, Message.class));
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
