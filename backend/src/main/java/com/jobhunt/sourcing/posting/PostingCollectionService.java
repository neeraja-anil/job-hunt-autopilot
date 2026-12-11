package com.jobhunt.sourcing.posting;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.CollectionReport.SourceResult;
import com.jobhunt.sourcing.PostingCollector;
import com.jobhunt.sourcing.source.AtsBoardSource;
import com.jobhunt.sourcing.source.BoardFetch;
import com.jobhunt.sourcing.source.ConsumedMessage;
import com.jobhunt.sourcing.source.FetchBatch;
import com.jobhunt.sourcing.source.FetchContext;
import com.jobhunt.sourcing.source.JobSource;
import com.jobhunt.sourcing.source.NormalizedPosting;
import com.jobhunt.sourcing.source.WatchedBoard;
import com.jobhunt.sourcing.watchlist.NameGuessProbe;
import com.jobhunt.sourcing.watchlist.WatchListService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link PostingCollector}: fetches each source outside any transaction, then stores its batch in one transaction
 * of its own (AD-2):
 * <ul>
 * <li>a {@code (source_name, external_id)} already stored is counted as already seen;</li>
 * <li>a posting matching a canonical posting first seen in the last 30 days on normalized company, title and
 * location is credited to it as one more source row and never creates a second posting (AD-17);</li>
 * <li>anything else is a new canonical posting, {@code first_seen_at} now from the platform Clock, stored as
 * {@code NEW} when eligible and {@code DROPPED(STALE)} otherwise (AD-4);</li>
 * <li>during a source's first successful collection, its baseline, every new posting is {@code DROPPED(STALE)};</li>
 * <li>the published contacts of a new posting, or of a credited duplicate, are stored against the canonical posting,
 * each {@code (kind, value)} once per posting; an already-seen posting's contacts are not looked at.</li>
 * </ul>
 * A source that fails, while fetching or storing, stores nothing and records no baseline; the others carry on.
 * Identity, dedupe and credit are {@link PostingStore}'s, shared with the user's paste.
 * <p>
 * Watch-list boards (CAP-12, AD-19): collection starts with the name-guess probe ({@link NameGuessProbe}), whose
 * failure never fails the Run. The active boards then go to the ATS adapters in the {@link FetchContext}, and each
 * board's postings are stored as a source of their own would be: in their own transaction, baselined under
 * {@code {ats}:{token}}, so a failing board loses nothing of another. Each board's fetch time, job count or error is
 * saved on the watch list. The report has one row per ATS with boards (an ATS with none has no row), its counts
 * summed over its boards; it fails only when every one of its boards failed.
 * <p>
 * Alert emails (CAP-14): the {@link FetchContext} carries every {@code Message-ID} already consumed; the batch's
 * consumed messages are stored in the same transaction as its postings, so a storing failure consumes nothing and the
 * emails are read again on the next Run. A source that {@link JobSource#feedsWatchList() feeds the watch list} shows
 * each new posting to {@link WatchListService#notice} once stored; a failure there is only logged.
 * <p>
 * Before the dedupe match, a posting whose URL is the URL of a job the user pasted earlier is credited to that pasted
 * posting (AD-17): the same LinkedIn or Indeed job, however its link was written, is one posting.
 */
@Service
class PostingCollectionService implements PostingCollector {

	private static final Logger log = LoggerFactory.getLogger(PostingCollectionService.class);

	private final List<JobSource> sources;

	private final List<AtsBoardSource> boardSources;

	private final WatchListService watchList;

	private final NameGuessProbe probe;

	private final CandidateProfile profile;

	private final PostingStore store;

	private final SourceBaselineRepository baselines;

	private final AlertMessageRepository alertMessages;

	private final Clock clock;

	private final TransactionTemplate tx;

	PostingCollectionService(List<JobSource> sources, List<AtsBoardSource> boardSources, WatchListService watchList,
			NameGuessProbe probe, CandidateProfile profile, PostingStore store, SourceBaselineRepository baselines,
			AlertMessageRepository alertMessages, Clock clock, PlatformTransactionManager transactionManager) {
		this.sources = sources.stream().sorted(Comparator.comparing(JobSource::name)).toList();
		this.boardSources = boardSources.stream().sorted(Comparator.comparing(AtsBoardSource::ats)).toList();
		this.watchList = watchList;
		this.probe = probe;
		this.profile = profile;
		this.store = store;
		this.baselines = baselines;
		this.alertMessages = alertMessages;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
	}

	@Override
	public CollectionReport collect(Instant runStart) {
		Objects.requireNonNull(runStart, "runStart");
		probeWatchList();
		FetchContext context = new FetchContext(runStart, profile.searchTerms(), watchList.activeBoards(),
				alertMessages.findAllMessageIds());
		List<SourceResult> results = new ArrayList<>(sources.stream().map(source -> collect(source, context)).toList());
		for (AtsBoardSource source : boardSources) {
			if (!context.boards(source.ats()).isEmpty()) {
				results.add(collectBoards(source, context));
			}
		}
		return new CollectionReport(runStart, results);
	}

	/** The name-guess probe; a failure is logged and never fails the Run. */
	private void probeWatchList() {
		try {
			probe.probeQueued();
		}
		catch (RuntimeException ex) {
			log.warn("The watch-list probe failed; the Run carries on", ex);
		}
	}

	/** One ATS's boards, each fetched, stored and baselined on its own; one row for the ATS. */
	private SourceResult collectBoards(AtsBoardSource source, FetchContext context) {
		List<BoardFetch> fetches;
		try {
			fetches = source.fetch(context);
		}
		catch (RuntimeException ex) {
			log.warn("Collecting {} boards failed while fetching: {}", source.name(), ex.getMessage());
			return SourceResult.failed(source.name(), message(ex));
		}
		int fetched = 0;
		int inserted = 0;
		int eligible = 0;
		int alreadySeen = 0;
		int duplicates = 0;
		int skipped = 0;
		boolean baseline = false;
		List<String> errors = new ArrayList<>();
		for (BoardFetch fetch : fetches) {
			WatchedBoard board = fetch.board();
			if (!fetch.succeeded()) {
				errors.add(board.token() + ": " + fetch.error());
				recordFailure(board, fetch.error());
				continue;
			}
			try {
				SourceResult result = tx.execute(status -> {
					Stored stored = store(board.baselineKey(), fetch.batch(), context.runStart());
					watchList.recordFetch(board, clock.instant(), fetch.batch().postings().size(), null);
					return stored.result();
				});
				log.info("Collected {}: {}", board, result);
				fetched += result.fetched();
				inserted += result.inserted();
				eligible += result.eligible();
				alreadySeen += result.alreadySeen();
				duplicates += result.duplicates();
				skipped += result.skipped();
				baseline |= result.baseline();
			}
			catch (RuntimeException ex) {
				log.warn("Collecting {} failed while storing; nothing from it was kept", board, ex);
				errors.add(board.token() + ": " + message(ex));
				recordFailure(board, message(ex));
			}
		}
		if (!fetches.isEmpty() && errors.size() == fetches.size()) {
			return SourceResult.failed(source.name(), "Every board failed: " + String.join("; ", errors));
		}
		return new SourceResult(source.name(), fetched, inserted, eligible, alreadySeen, duplicates, skipped, baseline,
				null);
	}

	/** Saves a board's failed fetch on the watch list; a failure to save is only logged. */
	private void recordFailure(WatchedBoard board, String error) {
		try {
			watchList.recordFetch(board, clock.instant(), null, error);
		}
		catch (RuntimeException ex) {
			log.warn("Could not save the failed fetch of {} on the watch list", board, ex);
		}
	}

	private SourceResult collect(JobSource source, FetchContext context) {
		FetchBatch batch;
		try {
			batch = source.fetch(context);
		}
		catch (RuntimeException ex) {
			log.warn("Collecting {} failed while fetching: {}", source.name(), ex.getMessage());
			return SourceResult.failed(source.name(), message(ex));
		}
		Stored stored;
		try {
			stored = tx.execute(status -> store(source.name(), batch, context.runStart()));
			log.info("Collected {}: {}", source.name(), stored.result());
		}
		catch (RuntimeException ex) {
			log.warn("Collecting {} failed while storing; nothing from it was kept", source.name(), ex);
			return SourceResult.failed(source.name(), message(ex));
		}
		if (source.feedsWatchList()) {
			stored.inserted().forEach(posting -> noticeOnWatchList(source, posting));
		}
		return stored.result();
	}

	/** Shows a new posting to the watch list; a failure is logged and never fails the source. */
	private void noticeOnWatchList(JobSource source, NormalizedPosting posting) {
		try {
			watchList.notice(posting);
		}
		catch (RuntimeException ex) {
			log.warn("The watch list could not take note of a {} posting from {}", source.name(), posting.company(), ex);
		}
	}

	/**
	 * Stores a batch, its consumed alert emails and, on its first success, the source's baseline, in the caller's
	 * transaction.
	 */
	private Stored store(String sourceKey, FetchBatch batch, Instant runStart) {
		boolean baseline = !baselines.existsById(sourceKey);
		int inserted = 0;
		int eligible = 0;
		int alreadySeen = 0;
		int duplicates = 0;
		List<NormalizedPosting> insertedPostings = new ArrayList<>();
		for (NormalizedPosting posting : batch.postings()) {
			if (store.alreadySeen(posting)) {
				alreadySeen++;
				continue;
			}
			Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
			Optional<Posting> canonical = store.pastedTwin(posting).or(() -> store.canonicalFor(posting, now));
			if (canonical.isPresent()) {
				store.credit(canonical.get(), posting, now);
				duplicates++;
				continue;
			}
			boolean isEligible = !baseline
					&& Eligibility.eligible(posting.postedAt(), posting.dateSemantic(), now, runStart);
			store.insert(posting, now, isEligible);
			insertedPostings.add(posting);
			inserted++;
			if (isEligible) {
				eligible++;
			}
		}
		for (ConsumedMessage message : batch.consumedMessages()) {
			if (!alertMessages.existsById(message.messageId())) {
				alertMessages.save(new AlertMessage(message, clock.instant()));
			}
		}
		if (baseline) {
			baselines.save(new SourceBaseline(sourceKey, clock.instant()));
		}
		store.flush();
		alertMessages.flush();
		return new Stored(new SourceResult(sourceKey, batch.postings().size(), inserted, eligible, alreadySeen,
				duplicates, batch.skipped(), baseline, null), insertedPostings);
	}

	/** A stored batch: its result, and the postings it inserted as new canonical postings. */
	private record Stored(SourceResult result, List<NormalizedPosting> inserted) {
	}

	private static String message(RuntimeException ex) {
		return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
	}

}
