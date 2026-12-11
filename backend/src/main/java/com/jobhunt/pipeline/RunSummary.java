package com.jobhunt.pipeline;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One stored Run.
 * @param finishedAt {@code null} while {@link RunStatus#RUNNING}
 * @param error why the Run failed, or {@code null}
 * @param sources the collection step's per-source results, by source name; empty for a targeted Run, or when
 * collection did not finish
 */
public record RunSummary(UUID id, RunKind kind, RunTrigger trigger, RunStatus status, Instant startedAt,
		Instant finishedAt, String error, int llmCalls, long llmInputTokens, long llmOutputTokens,
		List<RunSourceSummary> sources) {

	public RunSummary {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(trigger, "trigger");
		Objects.requireNonNull(status, "status");
		Objects.requireNonNull(startedAt, "startedAt");
		sources = List.copyOf(sources);
	}

	/**
	 * @param newPostings postings stored as new canonical postings (eligible or stale)
	 * @param eligible of {@code newPostings}, those within 24h
	 * @param error why the source failed, or {@code null} when it succeeded
	 */
	public record RunSourceSummary(String source, int fetched, int newPostings, int eligible, String error) {
	}

}
