package com.jobhunt.inbox.runhealth;

import java.time.Instant;
import java.time.OffsetDateTime;

import com.jobhunt.pipeline.RunHistory;
import com.jobhunt.pipeline.RunSummary;
import com.jobhunt.platform.Ist;
import com.jobhunt.scoring.ScoringEngines;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Composes run health from {@link RunHistory} and {@link ScoringEngines}. Query-only. */
@Service
class RunHealthService {

	private final RunHistory history;

	private final ScoringEngines engines;

	RunHealthService(RunHistory history, ScoringEngines engines) {
		this.history = history;
		this.engines = engines;
	}

	/**
	 * Reads everything from one snapshot, so the last Run's status and the running flag agree. The last Run is the
	 * latest full Run, so a targeted Run never hides the morning's per-source results; {@code running} covers both
	 * kinds.
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	RunHealth current() {
		RunHealthRun last = history.lastFullRun().map(RunHealthService::view).orElse(null);
		ScoringEngines.Active scoring = engines.active();
		return new RunHealth(history.anyRunning(), last,
				ZeroResults.flagged(history.lastFinishedFullRuns(ZeroResults.RUNS)),
				new RunHealthScoring(scoring.engine(), scoring.llmConfigured()));
	}

	private static RunHealthRun view(RunSummary run) {
		return new RunHealthRun(run.id(), run.kind(), run.trigger(), run.status(), ist(run.startedAt()),
				ist(run.finishedAt()), run.error(), run.llmCalls(), run.llmInputTokens(), run.llmOutputTokens(),
				run.sources()
					.stream()
					.map(source -> new RunHealthSource(source.source(), source.fetched(), source.newPostings(),
							source.eligible(), source.error()))
					.toList());
	}

	private static OffsetDateTime ist(Instant instant) {
		return instant == null ? null : instant.atZone(Ist.ZONE).toOffsetDateTime();
	}

}
