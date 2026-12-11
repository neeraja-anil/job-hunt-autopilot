package com.jobhunt.pipeline.run;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.jobhunt.contacts.ContactsAttempt;
import com.jobhunt.contacts.ContactsReport;
import com.jobhunt.contacts.PostingContacts;
import com.jobhunt.pipeline.RunStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * A Run's contacts step (CAP-4, AD-20): every {@code SCORED} posting in a full Run, or the Run's own {@code SCORED}
 * postings in a targeted one, through {@code contacts}. Each posting attempt is a step row, stored as it happens.
 * The step then writes one run-wide {@code CONTACTS} row: {@code SUCCESS} when every attempt succeeded (or there was
 * nothing to do), {@code PARTIAL} with the problem when any posting failed, and {@code FAILED} with the error when
 * the step throws. It makes no Claude call.
 */
@Component
class ContactsStep {

	private static final Logger log = LoggerFactory.getLogger(ContactsStep.class);

	private final PostingContacts contacts;

	private final RunStore store;

	private final Clock clock;

	ContactsStep(PostingContacts contacts, RunStore store, Clock clock) {
		this.contacts = contacts;
		this.store = store;
		this.clock = clock;
	}

	/** @param postingIds a targeted Run's postings, or {@code null} for a full Run */
	StepResult run(UUID runId, List<UUID> postingIds) {
		Instant started = clock.instant();
		Consumer<ContactsAttempt> record = attempt -> record(runId, attempt);
		ContactsReport report;
		try {
			report = postingIds == null ? contacts.recordAllScored(record) : contacts.recordScored(postingIds, record);
		}
		catch (RuntimeException ex) {
			String error = "Contacts failed: " + RunExecutor.message(ex);
			log.warn("Run {} contacts step threw", runId, ex);
			store.insertStep(runId, StepAttempt.runWide(Step.CONTACTS, StepOutcome.FAILED, error, started, clock.instant()));
			return new StepResult(RunStatus.FAILED, error);
		}
		StepResult result = report.complete() ? StepResult.SUCCESS : new StepResult(RunStatus.PARTIAL, report.problem());
		StepAttempt summary = StepAttempt.runWide(Step.CONTACTS,
				report.complete() ? StepOutcome.SUCCESS : StepOutcome.PARTIAL, report.problem(), started,
				clock.instant());
		try {
			store.insertStep(runId, summary);
		}
		catch (RuntimeException ex) {
			log.warn("Run {} could not log its contacts step", runId, ex);
		}
		log.info("Run {} step {}: {} ({} attempt(s), {} contact(s) recorded)", runId, Step.CONTACTS, summary.outcome(),
				report.attempts(), report.recorded());
		return result;
	}

	private void record(UUID runId, ContactsAttempt attempt) {
		StepOutcome outcome = attempt.failed() ? StepOutcome.FAILED : StepOutcome.SUCCESS;
		try {
			store.insertStep(runId, new StepAttempt(Step.CONTACTS, attempt.postingId(), attempt.stageBefore().name(),
					attempt.stageAfter().name(), outcome, attempt.error(), attempt.startedAt(), attempt.finishedAt()));
		}
		catch (RuntimeException ex) {
			// The posting's own result is already committed; only the Run's log of it is lost.
			log.warn("Run {} could not log contacts of posting {}", runId, attempt.postingId(), ex);
		}
		log.info("Run {} step {} posting {} stage {} -> {}: {} ({})", runId, Step.CONTACTS, attempt.postingId(),
				attempt.stageBefore(), attempt.stageAfter(), outcome, attempt.failed() ? attempt.error()
						: attempt.published() + " published, " + attempt.extracted() + " extracted");
	}

}
