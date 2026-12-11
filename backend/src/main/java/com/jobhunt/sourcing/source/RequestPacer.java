package com.jobhunt.sourcing.source;

import java.time.Duration;

/**
 * Spaces one task's requests: {@link #beforeRequest()} pauses for the gap before every request but the first. One
 * instance per fetch or probe; not shared between threads.
 */
public final class RequestPacer {

	private final Duration gap;

	private boolean first = true;

	public RequestPacer(Duration gap) {
		this.gap = gap;
	}

	/**
	 * Call right before each request.
	 * @throws SourceFetchException when the pause is interrupted (the interrupt flag is set again)
	 */
	public void beforeRequest() {
		if (first) {
			first = false;
			return;
		}
		if (gap.isZero() || gap.isNegative()) {
			return;
		}
		try {
			Thread.sleep(gap);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new SourceFetchException("Interrupted while pausing between requests", ex);
		}
	}

}
