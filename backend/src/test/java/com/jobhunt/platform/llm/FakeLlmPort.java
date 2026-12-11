package com.jobhunt.platform.llm;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * In-memory {@link LlmPort} for tests. Per {@link LlmUse} it answers each call with the next scripted step (an output,
 * or a failure to throw); with none queued it falls back to the use's responder, if one is set, and otherwise throws.
 * It records every request, and can act unconfigured (no API key). Thread-safe: Runs call it on their own thread.
 */
public class FakeLlmPort implements LlmPort {

	/** Tokens every scripted output reports. */
	public static final long INPUT_TOKENS = 100;

	public static final long OUTPUT_TOKENS = 20;

	private final Map<LlmUse, Deque<Object>> scripted = new EnumMap<>(LlmUse.class);

	private final Map<LlmUse, Function<LlmRequest<?>, Object>> responders = new EnumMap<>(LlmUse.class);

	private final List<LlmRequest<?>> requests = new ArrayList<>();

	private boolean configured = true;

	/** Queues an output for the next call of this use. */
	public synchronized FakeLlmPort enqueue(LlmUse use, Object output) {
		scripted.computeIfAbsent(use, key -> new ArrayDeque<>()).add(output);
		return this;
	}

	/** Queues a failure: the next call of this use throws it. */
	public synchronized FakeLlmPort enqueueFailure(LlmUse use, RuntimeException failure) {
		return enqueue(use, failure);
	}

	/**
	 * Answers every call of this use that has nothing queued; the function returns an output, or a
	 * {@link RuntimeException} to throw.
	 */
	public synchronized FakeLlmPort respondWith(LlmUse use, Function<LlmRequest<?>, Object> responder) {
		responders.put(use, responder);
		return this;
	}

	public synchronized FakeLlmPort configured(boolean configured) {
		this.configured = configured;
		return this;
	}

	/** Back to a configured port with nothing scripted and no requests. */
	public synchronized void reset() {
		scripted.clear();
		responders.clear();
		requests.clear();
		configured = true;
	}

	@Override
	public synchronized boolean configured() {
		return configured;
	}

	@Override
	public <T> LlmResponse<T> complete(LlmRequest<T> request) {
		Object step;
		synchronized (this) {
			if (!configured) {
				throw new LlmNotConfiguredException();
			}
			requests.add(request);
			Deque<Object> queue = scripted.get(request.use());
			if (queue != null && !queue.isEmpty()) {
				step = queue.poll();
			}
			else if (responders.containsKey(request.use())) {
				step = responders.get(request.use()).apply(request);
			}
			else {
				throw new IllegalStateException("FakeLlmPort has no output queued for " + request.use());
			}
		}
		if (step instanceof RuntimeException failure) {
			throw failure;
		}
		return new LlmResponse<>(request.outputType().cast(step), INPUT_TOKENS, OUTPUT_TOKENS);
	}

	public synchronized List<LlmRequest<?>> requests() {
		return List.copyOf(requests);
	}

}
