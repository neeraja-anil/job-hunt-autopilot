package com.jobhunt.platform.llm;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaFallbacksParam;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.StructuredContentBlock;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredMessage;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.anthropic.models.messages.StructuredOutputConfig;
import com.anthropic.models.messages.StructuredTextBlock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * {@link LlmPort} on the Anthropic Java SDK: one non-streaming Messages call per request, with a structured output
 * derived from {@link LlmRequest#outputType()} and the model, effort and token limit configured for its
 * {@link LlmUse} (AD-10). No thinking, sampling parameters, tools or prefill. The SDK retries rate limits and server
 * errors twice. This is the only class that uses {@code com.anthropic.*} (ArchitectureRulesTest).
 * <p>
 * A use configured with {@code refusal-fallback: true} (drafting, on {@code claude-opus-5-5}) is called on the beta
 * Messages API with {@code fallbacks: "default"} and the
 * {@code server-side-fallback-2026-07-01} beta, so a request its safety classifiers decline is retried by the API on a
 * fallback model; the answer is read from the content after the last fallback block. A refusal that still stands is an
 * {@link LlmException}, as before. Other models (Haiku for scoring) use the plain Messages API.
 * <p>
 * With no API key the bean still exists, reports {@link #configured()} {@code false}, and never builds a client.
 */
@Component
public class AnthropicLlmAdapter implements LlmPort, DisposableBean {

	static final Duration TIMEOUT = Duration.ofSeconds(90);

	private static final Logger log = LoggerFactory.getLogger(AnthropicLlmAdapter.class);

	private final LlmProperties properties;

	private final AnthropicClient client;

	public AnthropicLlmAdapter(LlmProperties properties) {
		this.properties = Objects.requireNonNull(properties, "properties");
		this.client = properties.configured()
				? AnthropicOkHttpClient.builder().apiKey(properties.apiKey()).timeout(TIMEOUT).build() : null;
		if (client == null) {
			log.warn("ANTHROPIC_API_KEY is not set: Runs skip every step that needs Claude");
		}
	}

	@Override
	public boolean configured() {
		return client != null;
	}

	@Override
	public <T> LlmResponse<T> complete(LlmRequest<T> request) {
		Objects.requireNonNull(request, "request");
		if (client == null) {
			throw new LlmNotConfiguredException();
		}
		LlmProperties.UseConfig use = properties.use(request.use());
		if (refusalFallback(use)) {
			com.anthropic.models.beta.messages.StructuredMessage<T> message;
			try {
				message = client.beta().messages().create(betaParams(use, request));
			}
			catch (AnthropicServiceException ex) {
				throw new LlmException("Claude API error (HTTP " + ex.statusCode() + "): " + ex.getMessage(), ex);
			}
			catch (AnthropicException ex) {
				throw new LlmException("Claude call failed: " + ex.getMessage(), ex);
			}
			return toResponse(message, request.outputType());
		}
		StructuredMessage<T> message;
		try {
			message = client.messages().create(params(use, request));
		}
		catch (AnthropicServiceException ex) {
			throw new LlmException("Claude API error (HTTP " + ex.statusCode() + "): " + ex.getMessage(), ex);
		}
		catch (AnthropicException ex) {
			throw new LlmException("Claude call failed: " + ex.getMessage(), ex);
		}
		return toResponse(message, request.outputType());
	}

	/**
	 * A response as an {@link LlmResponse}, or an {@link LlmException} carrying its tokens when Claude refused, was
	 * cut off at max-tokens, returned no structured content, or returned output that does not fit {@code type}.
	 */
	static <T> LlmResponse<T> toResponse(StructuredMessage<T> message, Class<T> type) {
		long input = message.usage().inputTokens();
		long output = message.usage().outputTokens();
		StopReason stop = message.stopReason().orElse(null);
		if (StopReason.REFUSAL.equals(stop)) {
			throw new LlmException("Claude refused the request", input, output, null);
		}
		if (StopReason.MAX_TOKENS.equals(stop)) {
			throw new LlmException("Claude's output was cut off at max-tokens", input, output, null);
		}
		List<T> outputs;
		try {
			outputs = message.content()
				.stream()
				.flatMap(block -> block.text().stream())
				.map(StructuredTextBlock::text)
				.toList();
		}
		catch (AnthropicException | IllegalArgumentException ex) {
			throw new LlmException("Claude's output did not fit " + type.getSimpleName() + ": " + ex.getMessage(), input,
					output, ex);
		}
		if (outputs.isEmpty() || outputs.getFirst() == null) {
			throw new LlmException("Claude returned no structured output (stop reason " + stop + ")", input, output,
					null);
		}
		return new LlmResponse<>(outputs.getFirst(), input, output);
	}

	/** Whether requests of this use opt into server-side refusal fallbacks. */
	static boolean refusalFallback(LlmProperties.UseConfig use) {
		return use.refusalFallback();
	}

	/**
	 * A beta Messages response as an {@link LlmResponse}: as {@link #toResponse(StructuredMessage, Class)}, reading
	 * only the content after the last fallback block (the fallback model's answer, when the first model refused).
	 */
	static <T> LlmResponse<T> toResponse(com.anthropic.models.beta.messages.StructuredMessage<T> message,
			Class<T> type) {
		long input = message.usage().inputTokens();
		long output = message.usage().outputTokens();
		BetaStopReason stop = message.stopReason().orElse(null);
		if (BetaStopReason.REFUSAL.equals(stop)) {
			throw new LlmException("Claude refused the request (the fallback refused too, or none applied)", input,
					output, null);
		}
		if (BetaStopReason.MAX_TOKENS.equals(stop)) {
			throw new LlmException("Claude's output was cut off at max-tokens", input, output, null);
		}
		List<T> outputs;
		try {
			List<StructuredContentBlock<T>> blocks = message.content();
			int start = 0;
			for (int i = 0; i < blocks.size(); i++) {
				if (blocks.get(i).isFallback()) {
					start = i + 1;
				}
			}
			outputs = blocks.subList(start, blocks.size())
				.stream()
				.flatMap(block -> block.text().stream())
				.map(com.anthropic.models.beta.messages.StructuredTextBlock::text)
				.toList();
		}
		catch (AnthropicException | IllegalArgumentException ex) {
			throw new LlmException("Claude's output did not fit " + type.getSimpleName() + ": " + ex.getMessage(), input,
					output, ex);
		}
		if (outputs.isEmpty() || outputs.getFirst() == null) {
			throw new LlmException("Claude returned no structured output (stop reason " + stop + ")", input, output,
					null);
		}
		return new LlmResponse<>(outputs.getFirst(), input, output);
	}

	/**
	 * The beta request with server-side refusal fallbacks ({@code fallbacks: "default"}); package-visible so a test can
	 * check it builds without a network call.
	 */
	static <T> com.anthropic.models.beta.messages.StructuredMessageCreateParams<T> betaParams(
			LlmProperties.UseConfig use, LlmRequest<T> request) {
		return com.anthropic.models.beta.messages.MessageCreateParams.builder()
			.model(use.model())
			.maxTokens(use.maxTokens())
			.system(request.system())
			.addUserMessage(request.prompt())
			.outputConfig(request.outputType(), BetaOutputConfig.Effort.of(use.effort()))
			.fallbacks(BetaFallbacksParam.ofDefault())
			.addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
			.build();
	}

	/** The request as the SDK sends it; package-visible so a test can check it builds without a network call. */
	static <T> StructuredMessageCreateParams<T> params(LlmProperties.UseConfig use, LlmRequest<T> request) {
		StructuredOutputConfig<T> output = StructuredOutputConfig.<T>builder()
			.format(request.outputType())
			.effort(OutputConfig.Effort.of(use.effort()))
			.build();
		return MessageCreateParams.builder()
			.model(use.model())
			.maxTokens(use.maxTokens())
			.system(request.system())
			.addUserMessage(request.prompt())
			.outputConfig(output)
			.build();
	}

	@Override
	public void destroy() {
		if (client != null) {
			client.close();
		}
	}

}
