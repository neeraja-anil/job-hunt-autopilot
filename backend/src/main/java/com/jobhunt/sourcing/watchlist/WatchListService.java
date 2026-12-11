package com.jobhunt.sourcing.watchlist;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.sourcing.CompanyNames;
import com.jobhunt.sourcing.source.AtsType;
import com.jobhunt.sourcing.source.BoardNotFoundException;
import com.jobhunt.sourcing.source.FetchBatch;
import com.jobhunt.sourcing.source.NormalizedPosting;
import com.jobhunt.sourcing.source.SourceFetchException;
import com.jobhunt.sourcing.source.WatchedBoard;
import com.jobhunt.sourcing.watchlist.WatchListException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The watch list of company ATS boards (CAP-12, AD-19), its one writer:
 * <ul>
 * <li>the user's writes ({@code /api/sourcing/watchlist}): {@link #add}, {@link #remove}, {@link #confirm},
 * {@link #reject};</li>
 * <li>{@link #notice}, called by {@code sourcing} for every pasted posting (and alert postings, from story 16): a link
 * on a known board adds that board {@link WatchStatus#ACTIVE}; with none, the company is queued for the name-guess
 * probe ({@link NameGuessProbe});</li>
 * <li>{@link #recordFetch}, called by collection after each board's fetch.</li>
 * </ul>
 * Excluded companies ({@code exclude.company}) are never added, proposed or probed. A {@link WatchStatus#REMOVED} or
 * {@link WatchStatus#REJECTED} board is never added or proposed automatically again; only the user's add brings it
 * back. A board that becomes {@link WatchStatus#ACTIVE} again forgets its baseline, so its next fetch is a baseline
 * (AD-4).
 */
@Service
public class WatchListService {

	/** Longest company name accepted. */
	static final int MAX_COMPANY = 300;

	/** Longest board link accepted. */
	static final int MAX_URL = 2_000;

	private static final Logger log = LoggerFactory.getLogger(WatchListService.class);

	private final WatchListStore store;

	private final ExcludedCompanies excluded;

	private final AtsSources sources;

	private final Clock clock;

	private final TransactionTemplate tx;

	WatchListService(WatchListStore store, ExcludedCompanies excluded, AtsSources sources, Clock clock,
			PlatformTransactionManager transactionManager) {
		this.store = store;
		this.excluded = excluded;
		this.sources = sources;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/** The active boards, for a full Run's {@code FetchContext}. */
	public List<WatchedBoard> activeBoards() {
		return store.withStatus(WatchStatus.ACTIVE).stream().map(WatchedCompany::board).toList();
	}

	/** The active boards and the proposals, for the watch-list page. */
	public WatchList list() {
		return new WatchList(store.withStatus(WatchStatus.ACTIVE), store.withStatus(WatchStatus.PROPOSED));
	}

	/**
	 * Records a board's latest fetch, for the page. Joins the caller's transaction when there is one.
	 * @param jobCount the jobs it returned; {@code null} when it failed
	 * @param error why it failed; {@code null} when it succeeded
	 */
	public void recordFetch(WatchedBoard board, Instant at, Integer jobCount, String error) {
		store.recordFetch(board.ats(), board.token(), at, jobCount, error);
	}

	/** {@link #notice(String, Collection)} with the posting's company, URL and apply URL. */
	public void notice(NormalizedPosting posting) {
		List<String> links = new ArrayList<>();
		if (posting.url() != null) {
			links.add(posting.url());
		}
		if (posting.applyUrl() != null && !posting.applyUrl().equals(posting.url())) {
			links.add(posting.applyUrl());
		}
		notice(posting.company(), links);
	}

	/**
	 * Learns from a posting the user pasted (or, from story 16, an alert email brought): each of its links on a known
	 * ATS board adds that board {@link WatchStatus#ACTIVE} with origin {@link WatchOrigin#APPLY_URL} (a proposal of it
	 * becomes active too; a removed or rejected one stays as it is). When no link is a board link and the company has
	 * no board on the list, the company is queued for the name-guess probe. An excluded company changes nothing.
	 * Runs in its own transaction; makes no request.
	 */
	public void notice(String company, Collection<String> links) {
		if (company == null || company.isBlank() || excluded.excluded(company)) {
			return;
		}
		String normalized = CompanyNames.normalize(company);
		if (normalized.isEmpty()) {
			return;
		}
		List<BoardUrls.Board> boards = links.stream()
			.map(BoardUrls::parse)
			.flatMap(Optional::stream)
			.distinct()
			.toList();
		tx.executeWithoutResult(status -> {
			Instant now = clock.instant();
			if (boards.isEmpty()) {
				if (!store.companyListed(normalized)) {
					store.enqueueProbe(normalized, company.strip(), now);
				}
				return;
			}
			for (BoardUrls.Board board : boards) {
				Optional<WatchedCompany> existing = store.find(board.ats(), board.token());
				if (existing.isEmpty()) {
					if (store.insert(company.strip(), normalized, board.ats(), board.token(), WatchStatus.ACTIVE,
							WatchOrigin.APPLY_URL, now, null)) {
						log.info("Watch list: added {} board '{}' for {} from a pasted link", board.ats().label(),
								board.token(), company);
					}
				}
				else if (existing.get().status() == WatchStatus.PROPOSED) {
					activate(existing.get(), WatchStatus.PROPOSED, WatchOrigin.APPLY_URL, null, now);
					log.info("Watch list: proposal {} board '{}' made active by a pasted link", board.ats().label(),
							board.token());
				}
			}
		});
	}

	/**
	 * Adds a board the user named: by its link, or its ATS and token, with its company (which may be left out only for
	 * a board already on the list, which keeps its name). The board is fetched once first; one that does
	 * not exist (or cannot be read) is refused and nothing is stored. A removed, rejected or proposed board becomes
	 * active again and its next fetch is a baseline; an active one is returned as it is, unfetched.
	 * @throws WatchListException {@link Reason#INVALID} for a bad request or a board that does not exist,
	 * {@link Reason#CONFLICT} for an excluded company
	 */
	public Added add(AddBoardRequest request) {
		String url = blankToNull(request.url());
		String company = blankToNull(request.company());
		AtsType ats;
		String token;
		if (url != null) {
			if (url.length() > MAX_URL) {
				throw new WatchListException(Reason.INVALID, "The link is longer than " + MAX_URL + " characters.");
			}
			BoardUrls.Board board = BoardUrls.parse(url)
				.orElseThrow(() -> new WatchListException(Reason.INVALID,
						"That is not a Greenhouse, Lever, Ashby or Workable board link (such as"
								+ " https://jobs.lever.co/acme)."));
			ats = board.ats();
			token = board.token();
		}
		else {
			if (request.ats() == null) {
				throw new WatchListException(Reason.INVALID, "Give a board link, or the ATS and board token.");
			}
			ats = request.ats();
			token = BoardUrls.token(request.token())
				.orElseThrow(() -> new WatchListException(Reason.INVALID,
						"The board token must be letters, digits, '.', '_' or '-' (at most 100)."));
		}
		if (company != null && company.length() > MAX_COMPANY) {
			throw new WatchListException(Reason.INVALID,
					"The company is longer than " + MAX_COMPANY + " characters.");
		}
		Optional<WatchedCompany> existing = store.find(ats, token);
		// Without a company: the one the list already names for this board; a board not on the list needs one.
		String name = company != null ? company
				: existing.map(WatchedCompany::company)
					.orElseThrow(() -> new WatchListException(Reason.INVALID, "The company is required."));
		if (excluded.excluded(name)) {
			throw new WatchListException(Reason.CONFLICT, name + " is excluded in your profile, so it is not watched.");
		}
		if (existing.isPresent() && existing.get().status() == WatchStatus.ACTIVE) {
			return new Added(existing.get(), false);
		}
		WatchedBoard board = new WatchedBoard(name, ats, token);
		FetchBatch batch;
		try {
			batch = sources.of(ats).fetchBoard(board);
		}
		catch (BoardNotFoundException ex) {
			throw new WatchListException(Reason.INVALID,
					"There is no " + ats.label() + " board '" + token + "'; nothing was added.");
		}
		catch (SourceFetchException ex) {
			throw new WatchListException(Reason.INVALID,
					"The " + ats.label() + " board '" + token + "' could not be read (" + ex.getMessage()
							+ "); nothing was added.");
		}
		int jobs = batch.postings().size();
		WatchedCompany added = tx.execute(status -> {
			Instant now = clock.instant();
			Optional<WatchedCompany> current = store.find(ats, token);
			if (current.isEmpty()) {
				store.insert(name, CompanyNames.normalize(name), ats, token, WatchStatus.ACTIVE, WatchOrigin.USER, now,
						jobs);
			}
			else if (current.get().status() != WatchStatus.ACTIVE) {
				activate(current.get(), current.get().status(), WatchOrigin.USER, company, now);
				store.recordFetch(ats, token, now, jobs, null);
			}
			return store.find(ats, token).orElseThrow();
		});
		log.info("Watch list: the user added {} ({} jobs now)", board, jobs);
		return new Added(added, true);
	}

	/**
	 * Removes an active board: it is no longer fetched, and never added automatically again.
	 * @throws WatchListException {@link Reason#NOT_FOUND}, or {@link Reason#CONFLICT} when it is not active
	 */
	public WatchedCompany remove(UUID id) {
		return move(id, WatchStatus.ACTIVE, WatchStatus.REMOVED, "Only an active board can be removed");
	}

	/**
	 * Confirms a proposal: the board becomes active, and its first fetch is a baseline.
	 * @throws WatchListException {@link Reason#NOT_FOUND}, or {@link Reason#CONFLICT} when it is not a proposal or its
	 * company is excluded
	 */
	public WatchedCompany confirm(UUID id) {
		WatchedCompany entry = store.find(id).orElseThrow(() -> notFound(id));
		if (excluded.excluded(entry.company())) {
			throw new WatchListException(Reason.CONFLICT,
					entry.company() + " is excluded in your profile, so it is not watched.");
		}
		return tx.execute(status -> {
			if (!activate(entry, WatchStatus.PROPOSED, null, null, clock.instant())) {
				throw conflict(id, "Only a proposal can be confirmed");
			}
			return store.find(id).orElseThrow();
		});
	}

	/**
	 * Rejects a proposal: it is never proposed again.
	 * @throws WatchListException {@link Reason#NOT_FOUND}, or {@link Reason#CONFLICT} when it is not a proposal
	 */
	public WatchedCompany reject(UUID id) {
		return move(id, WatchStatus.PROPOSED, WatchStatus.REJECTED, "Only a proposal can be rejected");
	}

	private WatchedCompany move(UUID id, WatchStatus from, WatchStatus to, String refusal) {
		return tx.execute(status -> {
			if (!store.move(id, from, to, null, null, null, clock.instant())) {
				store.find(id).orElseThrow(() -> notFound(id));
				throw conflict(id, refusal);
			}
			log.info("Watch list: entry {} {} -> {}", id, from, to);
			return store.find(id).orElseThrow();
		});
	}

	/**
	 * Makes a board active from {@code from} and forgets its baseline, in the caller's transaction.
	 * @return whether it moved
	 */
	private boolean activate(WatchedCompany entry, WatchStatus from, WatchOrigin origin, String company, Instant now) {
		boolean moved = store.move(entry.id(), from, WatchStatus.ACTIVE, origin, company,
				company == null ? null : CompanyNames.normalize(company), now);
		if (moved) {
			store.forgetBaseline(entry.board().baselineKey());
		}
		return moved;
	}

	private WatchListException conflict(UUID id, String refusal) {
		WatchedCompany now = store.find(id).orElseThrow(() -> notFound(id));
		return new WatchListException(Reason.CONFLICT,
				refusal + "; this one is " + now.status().name().toLowerCase(Locale.ROOT) + ".");
	}

	private static WatchListException notFound(UUID id) {
		return new WatchListException(Reason.NOT_FOUND, "No watch-list entry with id " + id);
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	/** The page's lists. */
	public record WatchList(List<WatchedCompany> active, List<WatchedCompany> proposals) {
	}

	/**
	 * A manual add's result.
	 * @param changed whether the board was added or made active; {@code false} when it was active already
	 */
	public record Added(WatchedCompany entry, boolean changed) {
	}

}
