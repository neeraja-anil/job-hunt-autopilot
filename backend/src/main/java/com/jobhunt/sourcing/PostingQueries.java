package com.jobhunt.sourcing;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Read-only access to postings and their credits, for the views {@code inbox} composes (AD-18). */
public interface PostingQueries {

	/**
	 * Postings in any of {@code stages}, first seen at or after {@code since}, newest first seen first. Every one in the
	 * window: callers keep {@code since} to a few days.
	 */
	List<PostingView> firstSeenSince(Collection<Stage> stages, Instant since);

	/**
	 * Postings the user restored that are still {@link Stage#NEW}, waiting for a Run to score them, first seen at or
	 * after {@code since}, newest first seen first.
	 */
	List<PostingView> restoredAwaitingScoreFirstSeenSince(Instant since);

	/**
	 * Postings {@link Stage#DROPPED} for {@code reason}, first seen at or after {@code since}, newest first seen first.
	 * Every one in the window: callers keep {@code since} to a few days.
	 */
	List<PostingView> droppedFirstSeenSince(DropReason reason, Instant since);

	/**
	 * The newest first seen postings that {@code search} matches, at most {@code limit}, with the total it matched.
	 */
	PostingPage search(PostingSearch search, int limit);

	/** Every source name some posting is credited to, sorted. */
	List<String> creditedSourceNames();

	/**
	 * The credit source names of the postings a source collects, as a Run names the source (AD-15): a Run's
	 * {@code alerts} row covers the {@code linkedin}, {@code indeed} and {@code naukri} credits; any other name is its
	 * own credit.
	 */
	Set<String> creditNamesOf(String runSourceName);

	/** One posting with its description; empty when there is none with that id. */
	Optional<PostingDetail> find(UUID postingId);

	/**
	 * The canonical posting of a job, matched as dedupe matches a duplicate (AD-17): normalized company, title and
	 * location (with no location restrictions), against postings first seen in the last 30 days, the earliest first
	 * seen winning. Any stage matches. Nothing is created.
	 * @param location {@code null} reads as blank
	 * @return the posting's id; empty when none matches
	 */
	Optional<UUID> findByDedupeKey(String company, String title, String location);

	/** A posting's current stage; empty when there is none with that id. */
	Optional<Stage> stageOf(UUID postingId);

	/**
	 * The credits of each of {@code postingIds}, in the order they were first seen, then by source name. A posting with
	 * no source rows, or an unknown id, has no entry.
	 */
	Map<UUID, List<PostingCredit>> credits(Collection<UUID> postingIds);

}
