package com.jobhunt.drafting.step;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import com.jobhunt.contacts.Contact;
import com.jobhunt.contacts.ContactQueries;
import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.drafting.DraftingAttempt;
import com.jobhunt.drafting.DraftingReport;
import com.jobhunt.drafting.Drafts;
import com.jobhunt.drafting.PostingDraft;
import com.jobhunt.drafting.engine.ClaudeEngine;
import com.jobhunt.drafting.engine.DraftChoice;
import com.jobhunt.drafting.engine.DraftInput;
import com.jobhunt.drafting.engine.FreeEngine;
import com.jobhunt.drafting.engine.MatchPoint;
import com.jobhunt.drafting.engine.SourceLabels;
import com.jobhunt.drafting.store.DraftStore;
import com.jobhunt.drafting.template.ApplicationEmailTemplate;
import com.jobhunt.drafting.template.DraftChecks;
import com.jobhunt.drafting.template.Placeholders;
import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmNotConfiguredException;
import com.jobhunt.platform.llm.LlmPort;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.sourcing.PostingClaims;
import com.jobhunt.sourcing.PostingCredit;
import com.jobhunt.sourcing.PostingForDrafting;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.PostingStages.RecordedFailure;
import com.jobhunt.sourcing.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link Drafts}. Each posting is one transaction: claim ({@code FOR UPDATE SKIP LOCKED}), the engine's choice (for
 * Claude the row lock is held across the call, so no other Run pays for the same posting), the filled template and
 * its checks, the draft row, then {@code CONTACTS_READY -> DRAFTED} by compare-and-set. The draft and the stage commit
 * together or not at all; a failure is recorded in the same transaction when the engine or the checks fail, or in one
 * of its own when the posting's transaction rolled back.
 * <p>
 * The signature is inserted here, by code, and never reaches Claude. The stored body keeps {@code {first_name}}
 * unfilled; {@code DraftReading} fills it from the posting's current contact.
 */
@Service
class DraftingService implements Drafts {

	/** At most this many {@code CONTACTS_READY} postings are considered by one full Run's drafting step. */
	static final int MAX_CANDIDATES = 10_000;

	private static final Logger log = LoggerFactory.getLogger(DraftingService.class);

	private final PostingClaims claims;

	private final PostingStages stages;

	private final PostingQueries postings;

	private final ContactQueries contacts;

	private final DraftStore store;

	private final LlmPort llm;

	private final CandidateProfile profile;

	private final FreeEngine free;

	private final ClaudeEngine claude;

	private final ApplicationEmailTemplate template;

	private final int cap;

	private final Clock clock;

	private final TransactionTemplate tx;

	DraftingService(PostingClaims claims, PostingStages stages, PostingQueries postings, ContactQueries contacts,
			DraftStore store, LlmPort llm, CandidateProfile profile, ApplicationEmailTemplate template,
			@Value("${jobhunt.scoring.max-llm-calls-per-run:300}") int cap, Clock clock,
			PlatformTransactionManager transactionManager) {
		this.claims = claims;
		this.stages = stages;
		this.postings = postings;
		this.contacts = contacts;
		this.store = store;
		this.llm = llm;
		this.profile = profile;
		this.free = new FreeEngine(profile);
		this.claude = new ClaudeEngine(llm, profile);
		this.template = template;
		this.cap = cap;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
	}

	@Override
	public DraftingReport draftAllReady(int llmCallsUsed, Consumer<DraftingAttempt> onAttempt) {
		return draft(claims.contactsReadyPostingIds(MAX_CANDIDATES), llmCallsUsed, onAttempt);
	}

	@Override
	public DraftingReport draftReady(Collection<UUID> postingIds, int llmCallsUsed,
			Consumer<DraftingAttempt> onAttempt) {
		return draft(claims.contactsReadyPostingIds(postingIds), llmCallsUsed, onAttempt);
	}

	private DraftingReport draft(List<UUID> candidates, int llmCallsUsed, Consumer<DraftingAttempt> onAttempt) {
		Objects.requireNonNull(onAttempt, "onAttempt");
		DraftEngine engine = llm.configured() ? DraftEngine.CLAUDE : DraftEngine.FREE;
		Tally tally = new Tally(Math.max(0, llmCallsUsed));
		for (UUID candidate : candidates) {
			Optional<DraftingAttempt> attempt = draftOne(candidate, engine, tally);
			attempt.ifPresent(done -> {
				tally.add(done);
				onAttempt.accept(done);
			});
		}
		if (tally.leftByCap > 0) {
			log.warn("Drafting reached the cap of {} Claude calls; {} posting(s) left CONTACTS_READY", cap,
					tally.leftByCap);
		}
		DraftingReport report = new DraftingReport(tally.attempts, tally.failed, tally.skippedNoKey, tally.leftByCap,
				cap, tally.llmCalls, tally.inputTokens, tally.outputTokens, engine);
		log.info("Drafting with {}: {} candidate(s), {}", engine, candidates.size(), report);
		return report;
	}

	/** One posting's attempt; empty when it was not attempted (not claimable, or Claude was capped or keyless). */
	private Optional<DraftingAttempt> draftOne(UUID postingId, DraftEngine engine, Tally tally) {
		Instant started = now();
		Call call = new Call();
		try {
			return tx.execute(status -> claims.claimContactsReady(postingId)
				.flatMap(posting -> draftClaimed(posting, engine, tally, call, started)));
		}
		catch (RuntimeException ex) {
			// The posting's transaction rolled back: no draft, stage unchanged. Record the failed attempt anew.
			String error = "Storing the draft failed: " + message(ex);
			log.warn("Posting {} drafting rolled back", postingId, ex);
			Stage after = recordFailure(postingId, error);
			return Optional.of(new DraftingAttempt(postingId, Stage.CONTACTS_READY, after, engine, null, error,
					call.calls, call.inputTokens, call.outputTokens, started, now()));
		}
	}

	private Optional<DraftingAttempt> draftClaimed(PostingForDrafting posting, DraftEngine engine, Tally tally,
			Call call, Instant started) {
		Optional<PostingDraft> existing = store.forPosting(posting.id());
		if (existing.isPresent()) {
			// Back through Retry or Restore: the draft is immutable and stays the posting's draft.
			advance(posting);
			return Optional.of(new DraftingAttempt(posting.id(), Stage.CONTACTS_READY, Stage.DRAFTED,
					existing.get().engine(), "kept the earlier draft", null, 0, 0, 0, started, now()));
		}
		DraftInput input = new DraftInput(posting, contactName(posting.id()));
		DraftChoice choice;
		if (engine == DraftEngine.CLAUDE) {
			if (tally.callsMade >= cap) {
				tally.leftByCap++;
				return Optional.empty();
			}
			call.calls = 1;
			try {
				choice = claude.choose(input);
			}
			catch (LlmNotConfiguredException ex) {
				call.calls = 0;
				tally.skippedNoKey++;
				return Optional.empty();
			}
			catch (LlmException ex) {
				call.inputTokens = ex.inputTokens();
				call.outputTokens = ex.outputTokens();
				return Optional.of(failed(posting, engine, message(ex), call, started));
			}
			call.inputTokens = choice.inputTokens();
			call.outputTokens = choice.outputTokens();
		}
		else {
			choice = free.choose(input);
		}
		Map<String, String> values = values(posting, choice);
		// The checks see the template and the engine's values only: what the posting says of itself (title, company,
		// source) is the job's own text and may contain braces or words such as "LPA Labs".
		Map<String, String> checked = new HashMap<>(values);
		checked.put(Placeholders.ROLE_TITLE, "");
		checked.put(Placeholders.COMPANY, "");
		checked.put(Placeholders.POSTED_ON_SOURCE, "");
		List<String> problems = DraftChecks.problems(Placeholders.fill(template.subject(), checked),
				Placeholders.fill(template.body(), checked).stripTrailing(), profile.availability());
		if (!problems.isEmpty()) {
			return Optional.of(failed(posting, engine, "The draft failed its checks: " + String.join("; ", problems),
					call, started));
		}
		// Stored with {first_name} left in: the greeting is filled from the current contact whenever the draft is read
		// or sent, so the stored text holds no name (DPDP) and a kept draft never greets an old contact.
		Map<String, String> stored = new HashMap<>(values);
		stored.remove(Placeholders.FIRST_NAME);
		String subject = Placeholders.fill(template.subject(), stored).strip();
		String body = Placeholders.fill(template.body(), stored).stripTrailing();
		store.insert(posting.id(), choice.engine(), choice.factIds(), profile.version(), subject, body, now());
		advance(posting);
		log.debug("Posting {}: {} draft citing {}", posting.id(), choice.engine(), choice.factIds());
		return Optional.of(new DraftingAttempt(posting.id(), Stage.CONTACTS_READY, Stage.DRAFTED, choice.engine(),
				"facts " + String.join(", ", choice.factIds()), null, call.calls, call.inputTokens, call.outputTokens,
				started, now()));
	}

	/** The placeholders' values; the signature, base city and availability come from the profile, here only. */
	private Map<String, String> values(PostingForDrafting posting, DraftChoice choice) {
		Map<String, String> values = new HashMap<>();
		values.put(Placeholders.ROLE_TITLE, posting.title().strip());
		values.put(Placeholders.COMPANY, posting.company().strip());
		values.put(Placeholders.FIRST_NAME, choice.firstName());
		values.put(Placeholders.POSTED_ON_SOURCE, SourceLabels.postedOn(firstSource(posting.id())));
		List<MatchPoint> points = choice.matchPoints();
		if (!points.isEmpty()) {
			values.put(Placeholders.MATCH_POINT_1, points.get(0).text());
		}
		if (points.size() > 1) {
			values.put(Placeholders.MATCH_POINT_2, points.get(1).text());
		}
		values.put(Placeholders.LOCATION_LINE, choice.locationLine());
		values.put(Placeholders.SIGNATURE, String.join("\n", profile.signature()));
		values.put(Placeholders.BASE_CITY, profile.locations().baseCity().strip());
		values.put(Placeholders.AVAILABILITY, profile.availability());
		return values;
	}

	/** The full name of the posting's first contact with a name; {@code null} when none has one. */
	private String contactName(UUID postingId) {
		return contacts.ofPosting(postingId)
			.contacts()
			.stream()
			.map(Contact::name)
			.filter(name -> name != null && !name.isBlank())
			.findFirst()
			.orElse(null);
	}

	/**
	 * The posting's first source, for "(posted on …)": a job the user pasted names the assisted site it was copied
	 * from (LinkedIn…), and no source when it was not one; {@code null} when there is none.
	 */
	private String firstSource(UUID postingId) {
		List<PostingCredit> credits = postings.credits(List.of(postingId)).getOrDefault(postingId, List.of());
		if (credits.isEmpty()) {
			return null;
		}
		PostingCredit first = credits.getFirst();
		return first.pasted() ? first.site() : first.sourceName();
	}

	private DraftingAttempt failed(PostingForDrafting posting, DraftEngine engine, String error, Call call,
			Instant started) {
		Stage after = stages.recordFailure(posting.id(), Stage.CONTACTS_READY, error)
			.map(RecordedFailure::stage)
			.orElseThrow(() -> new IllegalStateException("claimed posting " + posting.id() + " left CONTACTS_READY"));
		log.warn("Posting {} draft failed (attempt {}): {}", posting.id(), posting.attempts() + 1, error);
		return new DraftingAttempt(posting.id(), Stage.CONTACTS_READY, after, engine, null, error, call.calls,
				call.inputTokens, call.outputTokens, started, now());
	}

	/** The stage change, by compare-and-set; the posting is locked, so a miss means the store is inconsistent. */
	private void advance(PostingForDrafting posting) {
		if (!stages.advanceStage(posting.id(), Stage.CONTACTS_READY, Stage.DRAFTED)) {
			throw new IllegalStateException("claimed posting " + posting.id() + " left CONTACTS_READY before its draft");
		}
	}

	private Stage recordFailure(UUID postingId, String error) {
		try {
			return tx.execute(status -> stages.recordFailure(postingId, Stage.CONTACTS_READY, error))
				.map(RecordedFailure::stage)
				.orElseGet(() -> postings.stageOf(postingId).orElse(Stage.CONTACTS_READY));
		}
		catch (RuntimeException ex) {
			log.error("Posting {}: recording the failed attempt failed too", postingId, ex);
			return Stage.CONTACTS_READY;
		}
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private static String message(Throwable ex) {
		String message = ex.getMessage();
		return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
	}

	/** The Claude usage of one posting's attempt, kept outside its transaction so a rollback does not lose it. */
	private static final class Call {

		int calls;

		long inputTokens;

		long outputTokens;

	}

	private static final class Tally {

		/** Claude calls the Run has made, this step's included: the cap counts them all. */
		int callsMade;

		int attempts;

		int failed;

		int skippedNoKey;

		int leftByCap;

		int llmCalls;

		long inputTokens;

		long outputTokens;

		Tally(int callsMadeBefore) {
			this.callsMade = callsMadeBefore;
		}

		void add(DraftingAttempt attempt) {
			attempts++;
			if (attempt.failed()) {
				failed++;
			}
			llmCalls += attempt.llmCalls();
			callsMade += attempt.llmCalls();
			inputTokens += attempt.inputTokens();
			outputTokens += attempt.outputTokens();
		}

	}

}
