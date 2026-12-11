package com.jobhunt.sourcing;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * How a per-posting step finds and claims its postings: scoring takes {@link Stage#NEW} ones, the contacts step
 * {@link Stage#SCORED} ones, the drafting step {@link Stage#CONTACTS_READY} ones (AD-3). A claim is a row lock taken with
 * {@code FOR UPDATE SKIP LOCKED} inside the caller's transaction and held until it ends, so two Runs never work on
 * (or pay Claude for) the same posting.
 */
public interface PostingClaims {

	/** Ids of postings in {@code NEW}, oldest first seen first, at most {@code limit}. */
	List<UUID> newPostingIds(int limit);

	/** Of {@code among}, the ids of postings in {@code NEW}, oldest first seen first. */
	List<UUID> newPostingIds(Collection<UUID> among);

	/**
	 * Locks a posting that is in {@code NEW}. Must be called inside a transaction; the lock lasts until it ends.
	 * @return the posting, or empty when it does not exist, is not {@code NEW}, or another transaction holds its lock
	 * @throws org.springframework.transaction.IllegalTransactionStateException if there is no transaction
	 */
	Optional<PostingForScoring> claimNew(UUID postingId);

	/** Ids of postings in {@code SCORED}, oldest first seen first, at most {@code limit}. */
	List<UUID> scoredPostingIds(int limit);

	/** Of {@code among}, the ids of postings in {@code SCORED}, oldest first seen first. */
	List<UUID> scoredPostingIds(Collection<UUID> among);

	/**
	 * Locks a posting that is in {@code SCORED}, for the contacts step. Must be called inside a transaction; the lock
	 * lasts until it ends.
	 * @return the posting with its published contacts, or empty when it does not exist, is not {@code SCORED}, or
	 * another transaction holds its lock
	 * @throws org.springframework.transaction.IllegalTransactionStateException if there is no transaction
	 */
	Optional<PostingForContacts> claimScored(UUID postingId);

	/** Ids of postings in {@code CONTACTS_READY}, oldest first seen first, at most {@code limit}. */
	List<UUID> contactsReadyPostingIds(int limit);

	/** Of {@code among}, the ids of postings in {@code CONTACTS_READY}, oldest first seen first. */
	List<UUID> contactsReadyPostingIds(Collection<UUID> among);

	/**
	 * Locks a posting that is in {@code CONTACTS_READY}, for the drafting step. Must be called inside a transaction;
	 * the lock lasts until it ends.
	 * @return the posting, or empty when it does not exist, is not {@code CONTACTS_READY}, or another transaction holds
	 * its lock
	 * @throws org.springframework.transaction.IllegalTransactionStateException if there is no transaction
	 */
	Optional<PostingForDrafting> claimContactsReady(UUID postingId);

}
