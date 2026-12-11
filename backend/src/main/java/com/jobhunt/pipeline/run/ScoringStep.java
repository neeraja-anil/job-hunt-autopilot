package com.jobhunt.pipeline.run;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.jobhunt.pipeline.RunStatus;
import com.jobhunt.scoring.PostingScoring;
import com.jobhunt.scoring.ScoringAttempt;
import com.jobhunt.scoring.ScoringReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * A Run's scoring step (CAP-2): every {@code NEW} posting in a full Run, or the Run's own {@code NEW} postings in a
 * targeted one, through {@code scoring}, with whichever engine it has in force. Each posting attempt is a step row,
 * stored in one transaction with its Claude usage (none for the keyword engine) added to the Run, as it happens. The
 * step then writes one run-wide {@code SCORING} row: {@code SUCCESS} when everything was scored (or there was nothing
 * to do), {@code PARTIAL} with the problems when the call cap was reached, the Claude engine has no API key, or any
 * posting failed, and {@code FAILED} with the error when the step throws. The keyword engine never needs a key, so
 * a Run without one is not {@code PARTIAL} for it. The summary row's text names the engine ("engine KEYWORD", then any
 * problems), so every Run shows which engine scored it; the Run's own error carries only the problems.
 */
@Component
class ScoringStep {

	private static final Logger log = LoggerFactory.getLogger(ScoringStep.class);

	private final PostingScoring scoring;

	private final RunStore store;

	private final Clock clock;

	ScoringStep(PostingScoring scoring, RunStore store, Clock clock) {
		this.scoring = scoring;
		this.store = store;
		this.clock = clock;
	}

	/** @param postingIds a targeted Run's postings, or {@code null} for a full Run */
	StepResult run(UUID runId, List<UUID> postingIds) {
		Instant started = clock.instant();
		Consumer<ScoringAttempt> record = attempt -> record(runId, attempt);
		ScoringReport report;
		try {
			report = postingIds == null ? scoring.scoreAllNew(record) : scoring.scoreNew(postingIds, record);
		}
		catch (RuntimeException ex) {
			String error = "Scoring failed: " + RunExecutor.message(ex);
			log.warn("Run {} scoring threw", runId, ex);
			store.insertStep(runId, StepAttempt.runWide(Step.SCORING, StepOutcome.FAILED, error, started, clock.instant()));
			return new StepResult(RunStatus.FAILED, error);
		}
		StepResult result = report.complete() ? StepResult.SUCCESS
				: new StepResult(RunStatus.PARTIAL, String.join("; ", report.problems()));
		String text = "engine " + report.engine() + (result.error() == null ? "" : "; " + result.error());
		StepAttempt summary = StepAttempt.runWide(Step.SCORING,
				report.complete() ? StepOutcome.SUCCESS : StepOutcome.PARTIAL, text, started, clock.instant());
		try {
			store.insertStep(runId, summary);
		}
		catch (RuntimeException ex) {
			log.warn("Run {} could not log its scoring step", runId, ex);
		}
		log.info("Run {} step {}: {} ({})", runId, Step.SCORING, summary.outcome(), text);
		return result;
	}

	private void record(UUID runId, ScoringAttempt attempt) {
		StepOutcome outcome = attempt.failed() ? StepOutcome.FAILED : StepOutcome.SUCCESS;
		try {
			store.recordAttempt(runId, new StepAttempt(Step.SCORING, attempt.postingId(), attempt.stageBefore().name(),
					attempt.stageAfter().name(), outcome, attempt.error(), attempt.startedAt(), attempt.finishedAt()),
					attempt.llmCalls(), attempt.inputTokens(), attempt.outputTokens());
		}
		catch (RuntimeException ex) {
			// The posting's own result is already committed; only the Run's log of it is lost.
			log.warn("Run {} could not log scoring of posting {}", runId, attempt.postingId(), ex);
		}
		log.info("Run {} step {} posting {} stage {} -> {}: {} ({})", runId, Step.SCORING, attempt.postingId(),
				attempt.stageBefore(), attempt.stageAfter(), outcome,
				attempt.failed() ? attempt.error() : attempt.result() + ", " + attempt.detail());
	}

}
