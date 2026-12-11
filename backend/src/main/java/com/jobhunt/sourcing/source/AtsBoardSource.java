package com.jobhunt.sourcing.source;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.jobhunt.platform.http.OutboundHttp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * A scheduled source that reads company boards on one ATS (AD-2, AD-19): the boards arrive in the
 * {@link FetchContext}, and each one is fetched on its own, with one keyless GET of its public endpoint, so a failing
 * board loses nothing of another. Like every adapter it only fetches and maps, through platform {@link OutboundHttp}:
 * no database, profile or Clock.
 * <p>
 * Postings are credited to {@link AtsType#sourceName()}; their {@code external_id} is {@code {board_token}:{job id}}
 * and their company the watch-list entry's company. Requests carry {@link SourceJson#USER_AGENT} and are spaced at
 * least {@link #REQUEST_GAP} apart.
 */
public abstract class AtsBoardSource {

	static final Duration REQUEST_GAP = Duration.ofSeconds(1);

	private static final Logger log = LoggerFactory.getLogger(AtsBoardSource.class);

	private static final Map<String, String> HEADERS = Map.of("User-Agent", SourceJson.USER_AGENT, "Accept",
			"application/json");

	private final OutboundHttp http;

	private final Duration requestGap;

	/** @param requestGap the pause before every request but a fetch's first; tests pass zero */
	AtsBoardSource(OutboundHttp http, Duration requestGap) {
		this.http = http;
		this.requestGap = requestGap;
	}

	/** The ATS this adapter reads. */
	public abstract AtsType ats();

	/** The source name its postings are credited to, and its row in the collection report. */
	public final String name() {
		return ats().sourceName();
	}

	/**
	 * Fetches each of the context's boards of this ATS, in order, pausing between requests.
	 * @return one result per board; a board that failed (HTTP error, network failure, bad JSON) carries its error
	 */
	public List<BoardFetch> fetch(FetchContext context) {
		List<BoardFetch> results = new ArrayList<>();
		RequestPacer pacer = new RequestPacer(requestGap);
		for (WatchedBoard board : context.boards(ats())) {
			try {
				pacer.beforeRequest();
				results.add(BoardFetch.succeeded(board, fetchBoard(board)));
			}
			catch (RuntimeException ex) {
				log.warn("{} failed: {}", board, ex.getMessage());
				results.add(BoardFetch.failed(board, ex.getMessage() == null ? ex.getClass().getSimpleName()
						: ex.getMessage()));
				if (Thread.currentThread().isInterrupted()) {
					break;
				}
			}
		}
		return results;
	}

	/**
	 * Fetches one board's open jobs with one request, without pausing.
	 * @throws BoardNotFoundException when the ATS has no board with that token (HTTP 404)
	 * @throws SourceFetchException when the board cannot be read (HTTP error, network failure, bad JSON)
	 */
	public FetchBatch fetchBoard(WatchedBoard board) {
		if (board.ats() != ats()) {
			throw new IllegalArgumentException(board + " is not a " + ats().label() + " board");
		}
		URI uri = boardUri(board.token());
		JsonNode jobs = jobs(SourceJson.getJson(http, ats().label(), uri, HEADERS), uri);
		Map<String, NormalizedPosting> byId = new LinkedHashMap<>();
		Set<String> skipped = new HashSet<>();
		for (JsonNode job : jobs) {
			if (!listed(job)) {
				continue;
			}
			NormalizedPosting posting = job.isObject() ? map(board, job) : null;
			if (posting == null) {
				skipped.add(job.toString());
			}
			else {
				byId.putIfAbsent(posting.externalId(), posting);
			}
		}
		return new FetchBatch(new ArrayList<>(byId.values()), skipped.size());
	}

	/** The board's endpoint. */
	abstract URI boardUri(String token);

	/**
	 * The jobs array of the response.
	 * @throws SourceFetchException when the response has none
	 */
	abstract JsonNode jobs(JsonNode root, URI uri);

	/** The posting, or {@code null} when the job lacks a field every posting needs (counted as skipped). */
	abstract NormalizedPosting map(WatchedBoard board, JsonNode job);

	/** Whether the job is publicly listed; an unlisted one is left out, not skipped. */
	boolean listed(JsonNode job) {
		return true;
	}

	/** {@code {board_token}:{job id}}. */
	static String externalId(WatchedBoard board, String jobId) {
		return board.token() + ":" + jobId;
	}

	/** The location as displayed; {@value #NO_LOCATION} when the board states none. */
	static String location(String location) {
		return location == null || location.isBlank() ? NO_LOCATION : location.strip();
	}

	/** Shown for a job whose board states no location. */
	static final String NO_LOCATION = "Location not stated";

}
