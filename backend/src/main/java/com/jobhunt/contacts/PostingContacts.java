package com.jobhunt.contacts;

import java.util.Collection;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The contacts step's work (CAP-4, AD-20): takes {@code SCORED} postings one at a time, each in its own transaction
 * that claims the posting ({@code FOR UPDATE SKIP LOCKED}), records the contacts its sources published, then the
 * emails and Indian phone numbers a deterministic regex finds in its description (a value already recorded for the
 * posting is not recorded again), and moves it to {@code CONTACTS_READY} by compare-and-set. Zero contacts is a
 * success. No Claude call and no network request is made.
 * <p>
 * A failure records a failed attempt and leaves the posting {@code SCORED}; the third moves it to
 * {@code NEEDS_ATTENTION} (AD-3). The step goes on with the next posting.
 */
public interface PostingContacts {

	/**
	 * Records contacts for every {@code SCORED} posting, oldest first seen first.
	 * @param onAttempt called after each posting attempt, once its transaction has ended
	 */
	ContactsReport recordAllScored(Consumer<ContactsAttempt> onAttempt);

	/**
	 * Records contacts for those of {@code postingIds} that are {@code SCORED} (a targeted Run); the others are left
	 * alone.
	 * @param onAttempt called after each posting attempt, once its transaction has ended
	 */
	ContactsReport recordScored(Collection<UUID> postingIds, Consumer<ContactsAttempt> onAttempt);

}
