package com.jobhunt.drafting;

import java.util.Collection;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The drafting step's work (CAP-5, AD-3, AD-11): takes {@code CONTACTS_READY} postings one at a time, each in its own
 * transaction that claims the posting ({@code FOR UPDATE SKIP LOCKED}), fills the trusted application-email template
 * with the engine's values, runs the checks every draft must pass, stores the draft and moves the posting to
 * {@code DRAFTED} by compare-and-set. A posting that already has a draft (it came back through Retry or Restore) keeps
 * it and moves on with no new one.
 * <p>
 * The engine is Claude when an API key is set, otherwise the free fact matching. A failed check, a rejected Claude
 * answer or a Claude failure records a failed attempt and leaves the posting {@code CONTACTS_READY}; the third moves it
 * to {@code NEEDS_ATTENTION}. For Claude, the Run's call cap and a missing key follow the scoring rules: past the cap,
 * or with no key after all, postings stay {@code CONTACTS_READY} with no attempt counted.
 */
public interface Drafts {

	/**
	 * Drafts every {@code CONTACTS_READY} posting, oldest first seen first.
	 * @param llmCallsUsed Claude calls the Run has already made, which count toward its cap
	 * @param onAttempt called after each posting attempt, once its transaction has ended
	 */
	DraftingReport draftAllReady(int llmCallsUsed, Consumer<DraftingAttempt> onAttempt);

	/**
	 * Drafts those of {@code postingIds} that are {@code CONTACTS_READY} (a targeted Run); the others are left alone.
	 * @param llmCallsUsed Claude calls the Run has already made, which count toward its cap
	 * @param onAttempt called after each posting attempt, once its transaction has ended
	 */
	DraftingReport draftReady(Collection<UUID> postingIds, int llmCallsUsed, Consumer<DraftingAttempt> onAttempt);

}
