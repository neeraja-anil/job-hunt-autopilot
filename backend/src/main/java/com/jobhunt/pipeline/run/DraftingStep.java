package com.jobhunt.pipeline.run;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.jobhunt.drafting.DraftingAttempt;
import com.jobhunt.drafting.DraftingReport;
import com.jobhunt.drafting.Drafts;
import com.jobhunt.pipeline.RunStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * A Run's drafting step (CAP-5, AD-11), after contacts: every {@code CONTACTS_READY} posting in a full Run, or the
 * Run's own {@code CONTACTS_READY} postings in a targeted one, through {@code drafting}. The Claude calls the Run has
 * already made (scoring's) count toward the one per-Run cap. Each posting attempt is a step row, stored in one
 * transaction with its Claude usage (none for the free engine) added to the Run, as it happens. The step then writes
 * one run-wide {@code DRAFTING} row naming its engine ("engine FREE", then any problems): {@code SUCCESS} when every
 * draft was made (or there was nothing to do), {@code PARTIAL} when the cap was reached, Claude had no key after all,
 * or any posting failed, and {@code FAILED} with the error when the step throws.
 */
@Component
class DraftingStep {

	private static final Logger log = LoggerFactory.getLogger(DraftingStep.class);

	private final Drafts drafts;

	private final RunStore store;

	private final Clock clock;

	DraftingStep(Drafts drafts, RunStore store, Clock clock) {
		this.drafts = drafts;
		this.store = store;
		this.clock = clock;
	}

	/** @param postingIds a targeted Run's postings, or {@code null} for a full Run */
	StepResult run(UUID runId, List<UUID> postingIds) {
		Instant started = clock.instant();
		Consumer<DraftingAttempt> record = attempt -> record(runId, attempt);
		DraftingReport report;
		try {
			int used = store.llmCalls(runId);
			report = postingIds == null ? drafts.draftAllReady(used, record)
					: drafts.draftReady(postingIds, used, record);
		}
		catch (RuntimeException ex) {
			String error = "Drafting failed: " + RunExecutor.message(ex);
			log.warn("Run {} drafting step threw", runId, ex);
			store.insertStep(runId, StepAttempt.runWide(Step.DRAFTING, StepOutcome.FAILED, error, started, clock.instant()));
			return new StepResult(RunStatus.FAILED, error);
		}
		StepResult result = report.complete() ? StepResult.SUCCESS
				: new StepResult(RunStatus.PARTIAL, String.join("; ", report.problems()));
		String text = "engine " + report.engine() + (result.error() == null ? "" : "; " + result.error());
		StepAttempt summary = StepAttempt.runWide(Step.DRAFTING,
				report.complete() ? StepOutcome.SUCCESS : StepOutcome.PARTIAL, text, started, clock.instant());
		try {
			store.insertStep(runId, summary);
		}
		catch (RuntimeException ex) {
			log.warn("Run {} could not log its drafting step", runId, ex);
		}
		log.info("Run {} step {}: {} ({}; {} attempt(s))", runId, Step.DRAFTING, summary.outcome(), text,
				report.attempts());
		return result;
	}

	private void record(UUID runId, DraftingAttempt attempt) {
		StepOutcome outcome = attempt.failed() ? StepOutcome.FAILED : StepOutcome.SUCCESS;
		try {
			store.recordAttempt(runId, new StepAttempt(Step.DRAFTING, attempt.postingId(), attempt.stageBefore().name(),
					attempt.stageAfter().name(), outcome, attempt.error(), attempt.startedAt(), attempt.finishedAt()),
					attempt.llmCalls(), attempt.inputTokens(), attempt.outputTokens());
		}
		catch (RuntimeException ex) {
			// The posting's own result is already committed; only the Run's log of it is lost.
			log.warn("Run {} could not log drafting of posting {}", runId, attempt.postingId(), ex);
		}
		log.info("Run {} step {} posting {} stage {} -> {}: {} ({})", runId, Step.DRAFTING, attempt.postingId(),
				attempt.stageBefore(), attempt.stageAfter(), outcome,
				attempt.failed() ? attempt.error() : attempt.engine() + ", " + attempt.detail());
	}

}
