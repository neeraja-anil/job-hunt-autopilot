package com.jobhunt.sourcing.source;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One fetch's result.
 * @param postings the mapped postings, without duplicates of the same {@code external_id}
 * @param skipped records that could not be mapped and were left out
 * @param consumedMessages the alert emails this batch read (AD-2): stored with its postings, in the same transaction,
 * so they are not read again; empty for every source but the alerts
 */
public record FetchBatch(List<NormalizedPosting> postings, int skipped, List<ConsumedMessage> consumedMessages) {

	public FetchBatch {
		postings = List.copyOf(postings);
		if (skipped < 0) {
			throw new IllegalArgumentException("skipped must not be negative");
		}
		consumedMessages = List.copyOf(consumedMessages);
		Set<String> ids = new HashSet<>();
		for (ConsumedMessage message : consumedMessages) {
			if (!ids.add(message.messageId())) {
				throw new IllegalArgumentException("a message is consumed once: " + message.messageId());
			}
		}
	}

	/** A batch that consumed no alert email. */
	public FetchBatch(List<NormalizedPosting> postings, int skipped) {
		this(postings, skipped, List.of());
	}

}
