package com.jobhunt.scoring.score;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmNotConfiguredException;
import com.jobhunt.platform.llm.LlmPort;
import com.jobhunt.platform.llm.LlmProperties;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.scoring.PostingScore;
import com.jobhunt.scoring.PostingScoring;
import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.scoring.ScoringAttempt;
import com.jobhunt.scoring.ScoringEngine;
import com.jobhunt.scoring.ScoringEngines;
import com.jobhunt.scoring.ScoringAttempt.Result;
import com.jobhunt.scoring.ScoringReport;
import com.jobhunt.sourcing.PostingClaims;
import com.jobhunt.sourcing.PostingForScoring;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.PostingStages.RecordedFailure;
import com.jobhunt.sourcing.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link PostingScoring}. Each posting is one transaction: claim ({@code FOR UPDATE SKIP LOCKED}), prefilter, the
 * engine's score (for Claude, the row lock is held across the call, so no other Run can pay for the same posting),
 * score row, then the stage change. The score and the stage commit together or not at all. A failure is recorded
 * afterwards in a transaction of its own when the posting's transaction rolled back.
 * <p>
 * The engine is chosen once per step by {@link ScoringEngines}: {@link ClaudeScorer} or the free
 * {@link KeywordScorer}. The prefilter, the claim, the decision and the thresholds are the same for both. The keyword
 * engine makes no Claude call: it adds no tokens, is not counted against the call cap, and never needs a key.
 * <p>
 * A posting the user restored ({@link PostingForScoring#restored()}) qualifies whatever its score: no prefilter and no
 * threshold. A stored score of the kind the posting gets now decides it with no Claude call (full: {@code SCORED},
 * preliminary: {@code PRELIM_SCORED}); otherwise Claude scores it first, under the usual attempts rule and call cap.
 * The score row records that the decision was a user restore.
 */
@Service
@EnableConfigurationProperties(ScoringProperties.class)
class PostingScoringService implements PostingScoring {

	/** At most this many {@code NEW} postings are considered by one full Run's scoring step. */
	static final int MAX_CANDIDATES = 10_000;

	private static final Logger log = LoggerFactory.getLogger(PostingScoringService.class);

	private final PostingClaims claims;

	private final PostingStages stages;

	private final ScoreStore scores;

	private final ScoringEngines engines;

	private final CandidateProfile profile;

	private final ClaudeScorer claude;

	private final KeywordScorer keyword;

	private final int cap;

	private final Clock clock;

	private final TransactionTemplate tx;

	PostingScoringService(PostingClaims claims, PostingStages stages, ScoreStore scores, LlmPort llm,
			LlmProperties llmProperties, ScoringEngines engines, KeywordScorer keyword, CandidateProfile profile,
			ScoringProperties properties, Clock clock, PlatformTransactionManager transactionManager) {
		this.claims = claims;
		this.stages = stages;
		this.scores = scores;
		this.engines = engines;
		this.profile = profile;
		this.claude = new ClaudeScorer(llm, profile, llmProperties.use(LlmUse.SCORING).model());
		this.keyword = keyword;
		this.cap = properties.maxLlmCallsPerRun();
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
	}

	@Override
	public ScoringReport scoreAllNew(Consumer<ScoringAttempt> onAttempt) {
		return score(claims.newPostingIds(MAX_CANDIDATES), onAttempt);
	}

	@Override
	public ScoringReport scoreNew(Collection<UUID> postingIds, Consumer<ScoringAttempt> onAttempt) {
		return score(claims.newPostingIds(postingIds), onAttempt);
	}

	private ScoringReport score(List<UUID> candidates, Consumer<ScoringAttempt> onAttempt) {
		Objects.requireNonNull(onAttempt, "onAttempt");
		Tally tally = new Tally();
		ScoringEngines.Active active = engines.active();
		for (UUID candidate : candidates) {
			// Past the cap, postings are still claimed and prefiltered (free), but none goes to Claude.
			Optional<ScoringAttempt> attempt = scoreOne(candidate, active, tally.llmCalls >= cap, tally);
			attempt.ifPresent(done -> {
				tally.add(done);
				onAttempt.accept(done);
			});
		}
		if (tally.leftByCap > 0) {
			log.warn("Scoring reached the cap of {} Claude calls; {} posting(s) left NEW", cap, tally.leftByCap);
		}
		ScoringReport report = new ScoringReport(tally.attempts, tally.failed, tally.skippedNoKey, tally.leftByCap, cap,
				tally.llmCalls, tally.inputTokens, tally.outputTokens, active.engine());
		log.info("Scoring with {}: {} candidate(s), {}", active.engine(), candidates.size(), report);
		return report;
	}

	/**
	 * One posting's attempt; empty when it was not attempted (not claimable, or, for Claude, no API key or the cap was
	 * reached and the prefilter kept it).
	 */
	private Optional<ScoringAttempt> scoreOne(UUID postingId, ScoringEngines.Active active, boolean capped,
			Tally tally) {
		Instant started = now();
		Call call = new Call();
		try {
			return tx.execute(status -> {
				Optional<PostingForScoring> claimed = claims.claimNew(postingId);
				if (claimed.isEmpty()) {
					log.debug("Posting {} is no longer NEW or is claimed by another Run", postingId);
					return Optional.<ScoringAttempt>empty();
				}
				return decide(claimed.get(), active, capped, tally, call, started);
			});
		}
		catch (RuntimeException ex) {
			// The posting's transaction rolled back: no score row, stage unchanged. Record the failed attempt anew.
			String error = "Storing the score failed: " + message(ex);
			log.warn("Posting {} scoring rolled back", postingId, ex);
			Stage after = recordFailure(postingId, error);
			return Optional.of(new ScoringAttempt(postingId, Stage.NEW, after, Result.FAILED, null, error, call.calls,
					call.inputTokens, call.outputTokens, started, now()));
		}
	}

	private Optional<ScoringAttempt> decide(PostingForScoring posting, ScoringEngines.Active active, boolean capped,
			Tally tally, Call call, Instant started) {
		ScoringEngine engine = active.engine();
		ScoreKind kind = posting.hasDescription() ? ScoreKind.FULL : ScoreKind.PRELIM;
		if (posting.restored()) {
			// The user's Restore: no prefilter, and a stored score of the same kind decides with no Claude call.
			Optional<PostingScore> stored = scores.find(posting.id())
				.filter(score -> score.score() != null && score.kind() == kind);
			if (stored.isPresent()) {
				scores.markRestored(posting.id());
				Decision decision = Decision.restored(kind);
				apply(posting, decision);
				return Optional.of(attempt(posting, decision.stage(), Result.QUALIFIED,
						"restored: stored " + kind + " score " + stored.get().score() + " reused", call, started));
			}
		}
		else {
			Optional<String> rule = Prefilter.exclusion(posting, profile);
			if (rule.isPresent()) {
				scores.saveExcluded(posting.id(), kind, rule.get(), profile.version(), now(), engine);
				apply(posting, Decision.excluded());
				return Optional.of(attempt(posting, Stage.DROPPED, Result.EXCLUDED, "prefilter " + rule.get(), call,
						started));
			}
		}
		Scorer scorer = keyword;
		if (engine == ScoringEngine.CLAUDE) {
			if (!active.llmConfigured()) {
				tally.skippedNoKey++;
				return Optional.empty();
			}
			if (capped) {
				tally.leftByCap++;
				return Optional.empty();
			}
			scorer = claude;
			call.calls = 1;
		}
		ScoreResult score;
		try {
			score = scorer.score(posting);
		}
		catch (LlmNotConfiguredException ex) {
			call.calls = 0;
			tally.skippedNoKey++;
			return Optional.empty();
		}
		catch (RuntimeException ex) {
			if (ex instanceof LlmException failure) {
				call.inputTokens = failure.inputTokens();
				call.outputTokens = failure.outputTokens();
			}
			String error = message(ex);
			Stage after = stages.recordFailure(posting.id(), Stage.NEW, error)
				.map(RecordedFailure::stage)
				.orElseThrow(() -> new IllegalStateException("claimed posting " + posting.id() + " left NEW"));
			log.warn("Posting {} {} score failed (attempt {}): {}", posting.id(), kind, posting.attempts() + 1, error);
			return Optional.of(new ScoringAttempt(posting.id(), Stage.NEW, after, Result.FAILED, null, error, call.calls,
					call.inputTokens, call.outputTokens, started, now()));
		}
		call.inputTokens = score.inputTokens();
		call.outputTokens = score.outputTokens();
		Decision decision = posting.restored() ? Decision.restored(score.kind())
				: Decision.of(score.kind(), score.score(), score.disqualified(), profile.thresholds());
		scores.saveScore(posting.id(), score, profile.version(), now(), posting.restored());
		apply(posting, decision);
		Result result = decision.qualified() ? Result.QUALIFIED
				: score.disqualified() ? Result.EXCLUDED : Result.BELOW_THRESHOLD;
		String detail = score.engine() + " " + score.kind() + " score " + score.score()
				+ (score.disqualified() ? ", disqualifier: " + score.disqualifier() : "")
				+ (posting.restored() ? ", restored: qualified whatever the score" : "");
		return Optional.of(attempt(posting, decision.stage(), result, detail, call, started));
	}

	/** The stage change, by compare-and-set; the posting is locked, so a miss means the store is inconsistent. */
	private void apply(PostingForScoring posting, Decision decision) {
		boolean changed = decision.stage() == Stage.DROPPED
				? stages.drop(posting.id(), Stage.NEW, decision.dropReason())
				: stages.advanceStage(posting.id(), Stage.NEW, decision.stage());
		if (!changed) {
			throw new IllegalStateException("claimed posting " + posting.id() + " left NEW before its decision");
		}
	}

	private Stage recordFailure(UUID postingId, String error) {
		try {
			return tx.execute(status -> stages.recordFailure(postingId, Stage.NEW, error))
				.map(RecordedFailure::stage)
				.orElse(Stage.NEW);
		}
		catch (RuntimeException ex) {
			log.error("Posting {}: recording the failed attempt failed too", postingId, ex);
			return Stage.NEW;
		}
	}

	private ScoringAttempt attempt(PostingForScoring posting, Stage after, Result result, String detail, Call call,
			Instant started) {
		return new ScoringAttempt(posting.id(), Stage.NEW, after, result, detail, null, call.calls, call.inputTokens,
				call.outputTokens, started, now());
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

		int attempts;

		int failed;

		int skippedNoKey;

		int leftByCap;

		int llmCalls;

		long inputTokens;

		long outputTokens;

		void add(ScoringAttempt attempt) {
			attempts++;
			if (attempt.failed()) {
				failed++;
			}
			llmCalls += attempt.llmCalls();
			inputTokens += attempt.inputTokens();
			outputTokens += attempt.outputTokens();
		}

	}

}
