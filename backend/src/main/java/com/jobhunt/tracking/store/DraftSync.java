package com.jobhunt.tracking.store;

import java.util.UUID;

import com.jobhunt.drafting.DraftCompose;

import org.springframework.stereotype.Component;

/**
 * Tells {@code drafting} whether a draft still has an open application, after one of its applications changed status
 * or was removed: a draft is locked as sent while it has one, and freed for another Open in Gmail once it has none.
 * Used by the user's writes and by the No-response job alike. Joins the caller's transaction.
 */
@Component
public class DraftSync {

	private final ApplicationStore store;

	private final DraftCompose drafts;

	DraftSync(ApplicationStore store, DraftCompose drafts) {
		this.store = store;
		this.drafts = drafts;
	}

	/** Marks the draft sent exactly while it has an open application; does nothing for {@code null}. */
	public void sync(UUID draftId) {
		if (draftId != null) {
			drafts.markSent(draftId, store.openForDraft(draftId).isPresent());
		}
	}

}
