package com.jobhunt.sourcing.watchlist;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.jobhunt.sourcing.source.AtsType;
import com.jobhunt.sourcing.source.BoardNotFoundException;
import com.jobhunt.sourcing.source.FetchBatch;
import com.jobhunt.sourcing.source.RequestPacer;
import com.jobhunt.sourcing.source.WatchedBoard;
import com.jobhunt.sourcing.watchlist.WatchListStore.QueuedCompany;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The name-guess probe (CAP-12, AD-19), run at the start of a full Run's collection: up to {@value #BATCH} companies
 * queued by {@link WatchListService#notice} are probed, oldest first, each once. A company's tokens are its normalized
 * name without spaces ({@code acmelabs}) and with hyphens ({@code acme-labs}); each is tried on all four ATSs through
 * their board endpoints only (never a search or directory endpoint). A board that exists with at least one job
 * becomes a {@link WatchStatus#PROPOSED} entry, origin {@link WatchOrigin#NAME_GUESS}, for the user to confirm. A board
 * already on the list, in any status, is not requested again; an excluded company, or one that has a board on the
 * list by now, is not probed. Requests are spaced at least {@link #REQUEST_GAP} apart; a request that fails only means
 * no proposal.
 */
@Component
public class NameGuessProbe {

	/** Companies probed per Run at most. */
	static final int BATCH = 10;

	static final Duration REQUEST_GAP = Duration.ofSeconds(1);

	private static final Logger log = LoggerFactory.getLogger(NameGuessProbe.class);

	private final WatchListStore store;

	private final ExcludedCompanies excluded;

	private final AtsSources sources;

	private final Clock clock;

	private final Duration requestGap;

	@Autowired
	NameGuessProbe(WatchListStore store, ExcludedCompanies excluded, AtsSources sources, Clock clock) {
		this(store, excluded, sources, clock, REQUEST_GAP);
	}

	/** @param requestGap the pause before every request but the first; tests pass zero */
	NameGuessProbe(WatchListStore store, ExcludedCompanies excluded, AtsSources sources, Clock clock,
			Duration requestGap) {
		this.store = store;
		this.excluded = excluded;
		this.sources = sources;
		this.clock = clock;
		this.requestGap = requestGap;
	}

	/**
	 * Probes the next queued companies. Each company is marked probed once its requests are done, in its own write.
	 * @return the proposals made
	 */
	public int probeQueued() {
		List<QueuedCompany> queued = store.queuedForProbe(BATCH);
		RequestPacer pacer = new RequestPacer(requestGap);
		int proposals = 0;
		for (QueuedCompany company : queued) {
			if (Thread.currentThread().isInterrupted()) {
				break;
			}
			if (!excluded.excluded(company.company()) && !store.companyListed(company.normalizedCompany())) {
				proposals += probe(company, pacer);
			}
			store.markProbed(company.normalizedCompany(), clock.instant());
		}
		if (!queued.isEmpty()) {
			log.info("Watch list probe: {} companies probed, {} boards proposed", queued.size(), proposals);
		}
		return proposals;
	}

	private int probe(QueuedCompany company, RequestPacer pacer) {
		int proposals = 0;
		for (String token : tokens(company.normalizedCompany())) {
			for (AtsType ats : AtsType.values()) {
				if (store.find(ats, token).isPresent()) {
					continue;
				}
				Optional<Integer> jobs = jobs(new WatchedBoard(company.company(), ats, token), pacer);
				if (jobs.isPresent() && jobs.get() > 0 && store.insert(company.company(),
						company.normalizedCompany(), ats, token, WatchStatus.PROPOSED, WatchOrigin.NAME_GUESS,
						clock.instant(), jobs.get())) {
					log.info("Watch list probe: proposed {} board '{}' for {} ({} jobs)", ats.label(), token,
							company.company(), jobs.get());
					proposals++;
				}
				if (Thread.currentThread().isInterrupted()) {
					return proposals;
				}
			}
		}
		return proposals;
	}

	/** The board's job count; empty when it does not exist or could not be read. */
	private Optional<Integer> jobs(WatchedBoard board, RequestPacer pacer) {
		try {
			pacer.beforeRequest();
			FetchBatch batch = sources.of(board.ats()).fetchBoard(board);
			return Optional.of(batch.postings().size());
		}
		catch (BoardNotFoundException ex) {
			return Optional.empty();
		}
		catch (RuntimeException ex) {
			log.debug("Watch list probe: {} could not be read: {}", board, ex.getMessage());
			return Optional.empty();
		}
	}

	/** The normalized name without spaces, then with hyphens; each only when it is a valid token. */
	static List<String> tokens(String normalizedCompany) {
		Set<String> tokens = new LinkedHashSet<>();
		BoardUrls.token(normalizedCompany.replace(" ", "")).ifPresent(tokens::add);
		BoardUrls.token(normalizedCompany.replace(' ', '-')).ifPresent(tokens::add);
		return new ArrayList<>(tokens);
	}

}
