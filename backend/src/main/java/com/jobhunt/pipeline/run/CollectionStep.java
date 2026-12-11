package com.jobhunt.pipeline.run;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jobhunt.pipeline.RunStatus;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.CollectionReport.SourceResult;
import com.jobhunt.sourcing.PostingCollector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * A full Run's collection step: collects every source through {@code sourcing}, stores one row per source, and logs
 * the attempt. Its result is {@code SUCCESS} when every source succeeds, {@code PARTIAL} when some fail, and
 * {@code FAILED} when all fail or the step throws; the Run folds it with the scoring step's.
 */
@Component
class CollectionStep {

	private static final Logger log = LoggerFactory.getLogger(CollectionStep.class);

	private final PostingCollector collector;

	private final RunStore store;

	private final Clock clock;

	CollectionStep(PostingCollector collector, RunStore store, Clock clock) {
		this.collector = collector;
		this.store = store;
		this.clock = clock;
	}

	/** @return the Run's status and error after collection */
	StepResult run(UUID runId, Instant runStart) {
		Instant started = clock.instant();
		CollectionReport report;
		try {
			report = collector.collect(runStart);
		}
		catch (RuntimeException ex) {
			String error = "Collection failed: " + RunExecutor.message(ex);
			log.warn("Run {} collection threw", runId, ex);
			record(runId, StepAttempt.runWide(Step.COLLECTION, StepOutcome.FAILED, error, started, clock.instant()));
			return new StepResult(RunStatus.FAILED, error);
		}
		List<SourceResult> sources = report.sources();
		try {
			store.insertSources(runId, sources);
		}
		catch (RuntimeException ex) {
			String error = "Storing the collection results failed: " + RunExecutor.message(ex);
			log.warn("Run {} could not store its collection results", runId, ex);
			record(runId, StepAttempt.runWide(Step.COLLECTION, StepOutcome.FAILED, error, started, clock.instant()));
			return new StepResult(RunStatus.FAILED, error);
		}
		List<String> failed = sources.stream().filter(source -> !source.succeeded()).map(SourceResult::source).toList();
		RunStatus status = failed.isEmpty() ? RunStatus.SUCCESS
				: failed.size() == sources.size() ? RunStatus.FAILED : RunStatus.PARTIAL;
		String stepError = failed.isEmpty() ? null : "Failed sources: " + String.join(", ", failed);
		StepOutcome outcome = switch (status) {
			case SUCCESS -> StepOutcome.SUCCESS;
			case PARTIAL -> StepOutcome.PARTIAL;
			default -> StepOutcome.FAILED;
		};
		record(runId, StepAttempt.runWide(Step.COLLECTION, outcome, stepError, started, clock.instant()));
		return new StepResult(status, status == RunStatus.FAILED ? "Every source failed" : null);
	}

	private void record(UUID runId, StepAttempt attempt) {
		store.insertStep(runId, attempt);
		log.info("Run {} step {} posting {} stage {} -> {}: {}{}", runId, attempt.step(), attempt.postingId(),
				attempt.stageBefore(), attempt.stageAfter(), attempt.outcome(),
				attempt.error() == null ? "" : " (" + attempt.error() + ")");
	}

}
